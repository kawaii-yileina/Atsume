package com.elaina.search.controller.content;

import java.time.Duration;

import com.elaina.search.script.image.ImageProxy;
import com.elaina.search.script.image.ImageProxyResult;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 图片代理接口（A4.1 §9.8）：为需凭据的图片源代理拉取。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/image")
@RequiredArgsConstructor
public class ImageProxyController {

    private final ImageProxy imageProxy;

    /**
     * 代理图片：src 为原图地址（主机白名单 + SSRF 校验在 ImageProxy 内完成）。
     */
    @GetMapping("/proxy")
    public ResponseEntity<byte[]> proxy(@RequestParam("src") String src,
                                        @RequestParam(value = "referer", required = false) String referer,
                                        @RequestParam(value = "source", required = false) String source) {
        ImageProxyResult result = imageProxy.fetch(src, referer, source);
        CacheControl cacheControl = result.privateCache()
                ? CacheControl.maxAge(Duration.ofHours(1)).cachePrivate()
                : CacheControl.maxAge(Duration.ofHours(6)).cachePublic();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(result.contentType()))
                .cacheControl(cacheControl)
                .body(result.body());
    }
}
