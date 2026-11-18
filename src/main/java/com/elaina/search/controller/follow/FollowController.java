package com.elaina.search.controller.follow;

import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.annotation.RateLimit;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.vo.follow.FollowStatsVO;
import com.elaina.search.model.vo.follow.FollowStatusVO;
import com.elaina.search.model.vo.follow.FollowUserVO;
import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.service.follow.FollowService;
import com.elaina.search.service.user.UserService;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 用户关注接口。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/follow")
@RequiredArgsConstructor
public class FollowController {

    private final FollowService followService;

    private final UserService userService;

    @GetMapping("/stats")
    public BaseResponse<FollowStatsVO> stats(@RequestParam long userId) {
        ThrowUtils.throwIf(userId <= 0, ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(followService.stats(userId));
    }

    @GetMapping("/following")
    public BaseResponse<IPage<FollowUserVO>> following(
            @RequestParam long userId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize,
            HttpServletRequest httpRequest) {
        ThrowUtils.throwIf(userId <= 0, ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(followService.listFollowing(
                userId, currentUserIdOrZero(httpRequest), page, pageSize));
    }

    @GetMapping("/followers")
    public BaseResponse<IPage<FollowUserVO>> followers(
            @RequestParam long userId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize,
            HttpServletRequest httpRequest) {
        ThrowUtils.throwIf(userId <= 0, ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(followService.listFollowers(
                userId, currentUserIdOrZero(httpRequest), page, pageSize));
    }

    @GetMapping("/status")
    public BaseResponse<FollowStatusVO> status(@RequestParam long userId,
                                                HttpServletRequest httpRequest) {
        return ResultUtils.success(followService.status(
                currentUserIdOrZero(httpRequest), userId));
    }

    @PostMapping("/statuses")
    public BaseResponse<Map<Long, String>> statuses(@RequestBody List<Long> userIds,
                                                     HttpServletRequest httpRequest) {
        return ResultUtils.success(followService.batchStatus(
                currentUserIdOrZero(httpRequest), userIds));
    }

    @RateLimit(action = "follow", perSecond = 1.0)
    @PostMapping("/{userId}")
    public BaseResponse<Boolean> follow(@PathVariable long userId,
                                        HttpServletRequest httpRequest) {
        followService.follow(currentUserId(httpRequest), userId);
        return ResultUtils.success(true);
    }

    @PostMapping("/unfollow/{userId}")
    public BaseResponse<Boolean> unfollow(@PathVariable long userId,
                                          HttpServletRequest httpRequest) {
        followService.unfollow(currentUserId(httpRequest), userId);
        return ResultUtils.success(true);
    }

    private long currentUserId(HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        return loginUser.getId();
    }

    private long currentUserIdOrZero(HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUser(request);
        return loginUser == null ? 0L : loginUser.getId();
    }
}
