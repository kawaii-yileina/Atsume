package com.elaina.search.controller;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.datasource.SourceOption;
import com.elaina.search.manager.RateLimiterManager;
import com.elaina.search.manager.SearchFacade;
import com.elaina.search.model.dto.search.SearchRequest;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.model.enums.UserRoleEnum;
import com.elaina.search.model.vo.LoginUserVO;
import com.elaina.search.model.vo.SearchVO;
import com.elaina.search.service.FavoriteService;
import com.elaina.search.service.SearchHistoryService;
import com.elaina.search.service.UserService;
import com.elaina.search.utils.NetUtils;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 聚合搜索接口（公开）
 *
 * @author elaina
 */
@RestController
@RequestMapping("/search")
@Slf4j
@RequiredArgsConstructor
public class SearchController {

    private final SearchFacade searchFacade;

    private final RateLimiterManager rateLimiterManager;

    private final FavoriteService favoriteService;

    private final UserService userService;

    private final SearchHistoryService searchHistoryService;

    /**
     * 全源聚合搜索（网页/帖子/用户/图片并发聚合，单源降级）
     */
    @PostMapping("/all")
    public BaseResponse<SearchVO> searchAll(@RequestBody @Valid SearchRequest searchRequest,
                                            HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUser(request);
        recordHistory(loginUser, searchRequest);
        SearchVO vo = searchFacade.searchAll(searchRequest, searchContext(loginUser));
        favoriteService.fillFavoritedKeys(vo, userId(loginUser));
        return ResultUtils.success(vo);
    }

    /**
     * 分类深度搜索（web/picture 类涉实时爬虫，挂用户级限流 1 QPS）
     */
    @PostMapping("/type")
    public BaseResponse<SearchVO> searchByType(@RequestBody @Valid SearchRequest searchRequest,
                                               HttpServletRequest request) {
        String type = searchRequest.getType();
        if (SearchTypeEnum.WEB.getValue().equals(type) || SearchTypeEnum.PICTURE.getValue().equals(type)) {
            // 限流维度：按客户端 IP（登录用户维度由网关层补充）
            String dimension = NetUtils.getClientIp(request);
            rateLimiterManager.checkRate(dimension, "type-search:" + type);
        }
        LoginUserVO loginUser = userService.getLoginUser(request);
        recordHistory(loginUser, searchRequest);
        SearchVO vo = searchFacade.searchByType(searchRequest, searchContext(loginUser));
        favoriteService.fillFavoritedKeys(vo, userId(loginUser));
        return ResultUtils.success(vo);
    }

    /**
     * 列出某类型下的可选来源（搜索源筛选用，如 illustration/album 下的脚本源）
     */
    @GetMapping("/sources")
    public BaseResponse<List<SourceOption>> listSources(@RequestParam("type") String type,
                                                        HttpServletRequest request) {
        return ResultUtils.success(searchFacade.listSources(type, searchContext(userService.getLoginUser(request))));
    }

    /**
     * 记录搜索历史（需求 R10）：仅登录用户且只在第 1 页记录，翻页不重复写
     */
    private void recordHistory(LoginUserVO loginUser, SearchRequest searchRequest) {
        if (loginUser == null || searchRequest.getCurrent() > 1) {
            return;
        }
        searchHistoryService.record(loginUser.getId(), searchRequest.getSearchText());
    }

    /**
     * 收藏状态回填的用户 id（未登录返回 null，VO 不带 favoritedKeys）
     */
    private Long userId(LoginUserVO loginUser) {
        return loginUser == null ? null : loginUser.getId();
    }

    /**
     * 构造搜索上下文（A4.1 §9.9）：显式传递用户身份，脚本源据此做可见性过滤
     */
    private SearchContext searchContext(LoginUserVO loginUser) {
        if (loginUser == null) {
            return SearchContext.anonymous();
        }
        boolean admin = UserRoleEnum.ADMIN.getValue().equals(loginUser.getUserRole());
        return SearchContext.of(loginUser.getId(), admin);
    }
}
