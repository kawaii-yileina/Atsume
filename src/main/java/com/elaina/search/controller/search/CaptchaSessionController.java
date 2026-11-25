package com.elaina.search.controller.search;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.datasource.web.captcha.CaptchaSessionService;
import com.elaina.search.model.vo.captcha.CaptchaSessionVO;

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
 * 人工验证会话入口：打开浏览器、确认完成、轮询状态和取消。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/search/captcha")
@RequiredArgsConstructor
public class CaptchaSessionController {

    private final CaptchaSessionService captchaSessionService;

    @Data
    public static class StartRequest {

        @NotBlank(message = "来源不能为空")
        @Size(max = 100)
        private String source;

        @NotBlank(message = "验证地址不能为空")
        @Size(max = 2000)
        private String url;
    }

    @PostMapping("/sessions")
    public BaseResponse<CaptchaSessionVO> start(@RequestBody @Valid StartRequest request) {
        return ResultUtils.success(captchaSessionService.start(request.getSource(), request.getUrl()));
    }

    /**
     * 用户在浏览器窗口完成验证后调用，读取并保存 Cookie。
     */
    @PostMapping("/sessions/{id}/complete")
    public BaseResponse<CaptchaSessionVO> complete(@PathVariable String id) {
        return ResultUtils.success(captchaSessionService.complete(id));
    }

    @GetMapping("/sessions/{id}")
    public BaseResponse<CaptchaSessionVO> status(@PathVariable String id) {
        return ResultUtils.success(captchaSessionService.status(id));
    }

    @DeleteMapping("/sessions/{id}")
    public BaseResponse<Boolean> cancel(@PathVariable String id) {
        captchaSessionService.cancel(id);
        return ResultUtils.success(true);
    }
}
