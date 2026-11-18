package com.elaina.search.controller.discovery;

import java.util.List;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.vo.personal.DiscoveryItemVO;
import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.service.personal.DiscoveryService;
import com.elaina.search.service.user.UserService;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 发掘池接口（A3.3）：Feed 页数据 + 喜欢/不喜欢反馈闭环
 *
 * @author elaina
 */
@RestController
@RequestMapping("/discovery")
@RequiredArgsConstructor
public class DiscoveryController {

    private final DiscoveryService discoveryService;

    private final UserService userService;

    /**
     * 我的发掘 Feed（pending 状态，最新在前）
     */
    @GetMapping("/feed")
    public BaseResponse<List<DiscoveryItemVO>> feed(@RequestParam(defaultValue = "20") int limit,
                                                    HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        return ResultUtils.success(discoveryService.getFeed(loginUser.getId(), limit));
    }

    /**
     * 反馈：like → 强化画像；dislike → 弱化画像。反馈后条目移出 Feed
     */
    @PostMapping("/{id}/feedback")
    public BaseResponse<Boolean> feedback(@PathVariable long id,
                                          @RequestParam String action,
                                          HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        return ResultUtils.success(discoveryService.feedback(loginUser.getId(), id, action));
    }
}
