package com.elaina.search.controller.search;

import com.elaina.search.annotation.RateLimit;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.datasource.web.captcha.CaptchaSessionService;
import com.elaina.search.model.vo.captcha.CaptchaSessionVO;
import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.service.user.UserService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 人工验证会话入口，支持启动、提交、查询状态和取消。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/search/captcha")
@RequiredArgsConstructor
public class CaptchaSessionController {

    private final CaptchaSessionService captchaSessionService;

    private final UserService userService;

    @Data
    public static class StartRequest {

        @NotBlank(message = "来源不能为空")
        @Size(max = 100)
        private String source;

        @NotBlank(message = "验证地址不能为空")
        @Size(max = 2000)
        private String url;
    }

    @Data
    public static class SubmitRequest {

        @Size(max = 200)
        private String code;
    }

    @Data
    public static class ClickRequest {

        private double x;

        private double y;
    }

    @Data
    public static class TypeRequest {

        @Size(max = 200)
        private String text;
    }

    @RateLimit(action = "captcha-start", perSecond = 0.2)
    @PostMapping("/sessions")
    public BaseResponse<CaptchaSessionVO> start(@RequestBody @Valid StartRequest request,
                                                HttpServletRequest httpRequest) {
        LoginUserVO user = userService.getLoginUserMustLogin(httpRequest);
        return ResultUtils.success(captchaSessionService.start(request.getSource(), request.getUrl(),
                user.getId()));
    }

    @RateLimit(action = "captcha-submit", perSecond = 0.5)
    @PostMapping("/sessions/{id}/submit")
    public BaseResponse<CaptchaSessionVO> submit(@PathVariable String id,
                                                 @RequestBody @Valid SubmitRequest request,
                                                 HttpServletRequest httpRequest) {
        LoginUserVO user = userService.getLoginUserMustLogin(httpRequest);
        return ResultUtils.success(captchaSessionService.submit(id, request.getCode(), user.getId()));
    }

    @RateLimit(action = "captcha-click", perSecond = 2.0)
    @PostMapping("/sessions/{id}/click")
    public BaseResponse<CaptchaSessionVO> click(@PathVariable String id,
                                                @RequestBody @Valid ClickRequest request,
                                                HttpServletRequest httpRequest) {
        LoginUserVO user = userService.getLoginUserMustLogin(httpRequest);
        return ResultUtils.success(captchaSessionService.click(id, request.getX(), request.getY(),
                user.getId()));
    }

    @RateLimit(action = "captcha-type", perSecond = 2.0)
    @PostMapping("/sessions/{id}/type")
    public BaseResponse<CaptchaSessionVO> type(@PathVariable String id,
                                               @RequestBody @Valid TypeRequest request,
                                               HttpServletRequest httpRequest) {
        LoginUserVO user = userService.getLoginUserMustLogin(httpRequest);
        return ResultUtils.success(captchaSessionService.type(id, request.getText(), user.getId()));
    }

    @GetMapping("/sessions/{id}")
    public BaseResponse<CaptchaSessionVO> status(@PathVariable String id,
                                                 HttpServletRequest httpRequest) {
        LoginUserVO user = userService.getLoginUserMustLogin(httpRequest);
        return ResultUtils.success(captchaSessionService.status(id, user.getId()));
    }

    @DeleteMapping("/sessions/{id}")
    public BaseResponse<Boolean> cancel(@PathVariable String id, HttpServletRequest httpRequest) {
        LoginUserVO user = userService.getLoginUserMustLogin(httpRequest);
        captchaSessionService.cancel(id, user.getId());
        return ResultUtils.success(true);
    }
}
