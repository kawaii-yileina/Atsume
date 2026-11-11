package com.elaina.search.controller;

import java.util.List;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.manager.RateLimiterManager;
import com.elaina.search.model.vo.HotKeywordVO;
import com.elaina.search.model.vo.LoginUserVO;
import com.elaina.search.model.vo.SearchHistoryVO;
import com.elaina.search.service.SearchHistoryService;
import com.elaina.search.service.UserService;
import com.elaina.search.utils.NetUtils;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 搜索历史与热词接口（需求 R10）
 *
 * 历史相关接口必须登录且只能操作本人记录；热词与相关搜索按 IP 限流，防止被用来扫描全站搜索词。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/search")
@RequiredArgsConstructor
public class SearchHistoryController {

    /**
     * 热词/相关搜索的限流速率（每秒请求数）：页面加载一次各调用一次，留出刷新余量
     */
    private static final double INSIGHT_RATE_PER_SECOND = 5.0;

    private final SearchHistoryService searchHistoryService;

    private final UserService userService;

    private final RateLimiterManager rateLimiterManager;

    /**
     * 我的搜索历史（按最近搜索时间倒序）
     */
    @GetMapping("/history")
    public BaseResponse<List<SearchHistoryVO>> listHistory(@RequestParam(defaultValue = "10") int limit,
                                                           HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        return ResultUtils.success(searchHistoryService.listMy(loginUser.getId(), limit));
    }

    /**
     * 删除单条历史；归属校验在服务层完成
     */
    @DeleteMapping("/history/{id}")
    public BaseResponse<Boolean> removeHistory(@PathVariable("id") Long id, HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        return ResultUtils.success(searchHistoryService.remove(loginUser.getId(), id));
    }

    /**
     * 清空我的全部搜索历史
     */
    @DeleteMapping("/history")
    public BaseResponse<Integer> clearHistory(HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        return ResultUtils.success(searchHistoryService.clear(loginUser.getId()));
    }

    /**
     * 全站热搜词（公开，服务端缓存）
     */
    @GetMapping("/hot")
    public BaseResponse<List<HotKeywordVO>> listHot(@RequestParam(defaultValue = "8") int limit,
                                                   HttpServletRequest request) {
        rateLimiterManager.checkRate(NetUtils.getClientIp(request), "search-hot", INSIGHT_RATE_PER_SECOND);
        return ResultUtils.success(searchHistoryService.listHot(limit));
    }

    /**
     * 相关搜索词（登录用户只匹配本人历史；匿名用户只从公开热词中筛选）
     */
    @GetMapping("/suggest")
    public BaseResponse<List<HotKeywordVO>> listSuggestions(@RequestParam("q") String keyword,
                                                            @RequestParam(defaultValue = "6") int limit,
                                                            HttpServletRequest request) {
        rateLimiterManager.checkRate(NetUtils.getClientIp(request), "search-suggest", INSIGHT_RATE_PER_SECOND);
        LoginUserVO loginUser = userService.getLoginUser(request);
        Long userId = loginUser == null ? null : loginUser.getId();
        return ResultUtils.success(searchHistoryService.listSuggestions(userId, keyword, limit));
    }
}
