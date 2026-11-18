package com.elaina.search.controller.content;

import java.time.Duration;

import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.script.image.ImageProxy;
import com.elaina.search.script.image.ImageProxyResult;
import com.elaina.search.service.user.UserService;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 图片代理接口（A4.1 §9.8）：为需凭据的图片源按"看图人自己"的凭据代理拉取
 *
 * @author elaina
 */
@RestController
@RequestMapping("/image")
@RequiredArgsConstructor
public class ImageProxyController {

    private final ImageProxy imageProxy;

    private final UserService userService;

    /**
     * 代理图片：src 为原图地址（主机白名单 + SSRF 校验在 ImageProxy 内完成）
     */
    @GetMapping("/proxy")
    public ResponseEntity<byte[]> proxy(@RequestParam("src") String src,
                                        @RequestParam(value = "referer", required = false) String referer,
                                        HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUser(request);
        Long viewerUserId = loginUser == null ? null : loginUser.getId();
        ImageProxyResult result = imageProxy.fetch(src, viewerUserId, referer);
        CacheControl cacheControl = result.privateCache()
                ? CacheControl.maxAge(Duration.ofHours(1)).cachePrivate()
                : CacheControl.maxAge(Duration.ofHours(6)).cachePublic();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(result.contentType()))
                .cacheControl(cacheControl)
                .body(result.body());
    }
}
