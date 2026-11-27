package com.elaina.search.controller.content;

import java.io.InputStream;

import com.elaina.search.script.media.MediaProxyService;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/**
 * 本地视频代理接口：播放器通过它拉取 m3u8、分片和整段视频，从而与页面同源。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/media")
@RequiredArgsConstructor
@Slf4j
public class MediaProxyController {

    private final MediaProxyService mediaProxyService;

    /**
     * 同时支持 GET 和 HEAD：HEAD 只回响应头，播放器探测文件长度和是否支持 Range 时使用。
     */
    @RequestMapping(value = "/proxy", method = {RequestMethod.GET, RequestMethod.HEAD})
    public ResponseEntity<StreamingResponseBody> proxy(@RequestParam("src") String src,
                                   @RequestParam(value = "referer", required = false) String referer,
                                   @RequestParam(value = "source", required = false) String source,
                                   @RequestHeader(value = "Range", required = false) String range,
                                   HttpServletRequest request) {
        boolean headOnly = RequestMethod.HEAD.name().equalsIgnoreCase(request.getMethod());
        MediaProxyService.MediaResponse media = mediaProxyService.open(src,
                referer, source, range, headOnly);

        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.CONTENT_TYPE, contentType(media.contentType()));
        headers.set("X-Content-Type-Options", "nosniff");
        if (media.contentLength() >= 0) {
            headers.setContentLength(media.contentLength());
        }
        if (media.contentRange() != null) {
            headers.set(HttpHeaders.CONTENT_RANGE, media.contentRange());
        }
        if (media.acceptRanges() != null) {
            headers.set(HttpHeaders.ACCEPT_RANGES, media.acceptRanges());
        }
        if (media.cacheControl() != null) {
            headers.set(HttpHeaders.CACHE_CONTROL, media.cacheControl());
        }

        // 统一用 StreamingResponseBody 返回：Spring 只有在这种返回类型下才会走流式写出，
        // 否则会把它当成普通对象交给消息转换器，导致 500。
        StreamingResponseBody stream;
        if (headOnly) {
            stream = outputStream -> {
            };
        } else if (media.isPlaylist()) {
            byte[] playlist = media.playlistBody();
            stream = outputStream -> outputStream.write(playlist);
        } else {
            stream = outputStream -> {
                try (InputStream input = media.body()) {
                    input.transferTo(outputStream);
                } catch (java.io.IOException e) {
                    // 上游中断（EOF、连接被重置）和播放器主动关流都走 IOException。
                    // 响应已经以 video/* 发出，不能再交给异常处理器写 JSON，否则会二次报错。
                    log.debug("media stream interrupted, reason={}", e.getMessage());
                } catch (RuntimeException e) {
                    log.debug("media stream closed, reason={}", e.getMessage());
                }
            };
        }
        return ResponseEntity.status(media.status()).headers(headers).body(stream);
    }

    private String contentType(String raw) {
        String type = raw == null || raw.isBlank() ? "application/octet-stream" : raw;
        return type.startsWith("application/vnd.apple.mpegurl") ? type + "; charset=utf-8" : type;
    }
}
