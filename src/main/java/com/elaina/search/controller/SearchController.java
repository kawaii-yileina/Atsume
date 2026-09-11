package com.elaina.search.controller;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.datasource.SearchContext;
import com.elaina.search.manager.RateLimiterManager;
import com.elaina.search.manager.SearchFacade;
import com.elaina.search.model.dto.search.SearchRequest;
import com.elaina.search.model.enums.UserRoleEnum;
import com.elaina.search.model.vo.LoginUserVO;
import com.elaina.search.model.vo.SearchVO;
import com.elaina.search.service.FavoriteService;
import com.elaina.search.service.UserService;
import com.elaina.search.utils.NetUtils;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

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

    /**
     * 全源聚合搜索（网页/帖子/用户/图片并发聚合，单源降级）
     */
    @PostMapping("/all")
    public BaseResponse<SearchVO> searchAll(@RequestBody @Valid SearchRequest searchRequest,
                                            HttpServletRequest request) {
        SearchVO vo = searchFacade.searchAll(searchRequest, searchContext(request));
        favoriteService.fillFavoritedKeys(vo, currentUserId(request));
        return ResultUtils.success(vo);
    }

    /**
     * 分类深度搜索（web/picture 类涉实时爬虫，挂用户级限流 1 QPS）
     */
    @PostMapping("/type")
    public BaseResponse<SearchVO> searchByType(@RequestBody @Valid SearchRequest searchRequest,
                                               HttpServletRequest request) {
        String type = searchRequest.getType();
        if ("web".equals(type) || "picture".equals(type)) {
            // 限流维度：优先登录用户 id，其次 IP（防单 IP 多账号绕过由网关层补充）
            String dimension = NetUtils.getClientIp(request);
            rateLimiterManager.checkRate(dimension, "type-search:" + type);
        }
        SearchVO vo = searchFacade.searchByType(searchRequest, searchContext(request));
        favoriteService.fillFavoritedKeys(vo, currentUserId(request));
        return ResultUtils.success(vo);
    }

    /**
     * 收藏状态回填的登录态（未登录返回 null，VO 不带 favoritedKeys）
     */
    private Long currentUserId(HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUser(request);
        return loginUser == null ? null : loginUser.getId();
    }

    /**
     * 构造搜索上下文（A4.1 §9.9）：显式传递用户身份，脚本源据此做可见性过滤
     */
    private SearchContext searchContext(HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUser(request);
        if (loginUser == null) {
            return SearchContext.anonymous();
        }
        boolean admin = UserRoleEnum.ADMIN.getValue().equals(loginUser.getUserRole());
        return SearchContext.of(loginUser.getId(), admin);
    }
}
