package com.elaina.search.service.gallery;
import com.elaina.search.model.entity.user.User;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.utils.http.NetUtils;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 图集详情出站请求器（A2.3）：只负责"发请求"，不解析内容
 * 与脚本沙箱共用同一出站代理配置（被墙站点一致）；不跟随重定向。
 *
 * @author elaina
 */
@Component
@Slf4j
public class GalleryHttpFetcher {

    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36";

    private final ScriptProperties scriptProperties;

    private final HttpClient httpClient;

    public GalleryHttpFetcher(ScriptProperties scriptProperties) {
        this.scriptProperties = scriptProperties;
        HttpClient.Builder builder = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofMillis(scriptProperties.getHttpTimeoutMillis()));
        if (scriptProperties.getProxyHost() != null && !scriptProperties.getProxyHost().isBlank()
                && scriptProperties.getProxyPort() > 0) {
            builder.proxy(ProxySelector.of(new InetSocketAddress(
                    scriptProperties.getProxyHost(), scriptProperties.getProxyPort())));
        }
        this.httpClient = builder.build();
    }

    /**
     * 抓取文本响应；非 200 或网络异常抛业务异常（由调用方决定是否兜底）
     */
    public String fetch(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(scriptProperties.getHttpTimeoutMillis()))
                    .header("Accept", "text/html,application/json")
                    .header("User-Agent", USER_AGENT)
                    .GET()
                    .build();
            HttpResponse<byte[]> response =
                    httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                log.warn("gallery fetch failed, status={}, url={}", response.statusCode(), NetUtils.maskUrl(url));
                throw new BusinessException(ErrorCode.SYSTEM_ERROR, "图集源暂时不可用");
            }
            return new String(response.body(), StandardCharsets.UTF_8);
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "图集源暂时不可用");
        }
    }

    /**
     * 抓取文本响应；失败返回 null（供兜底策略静默降级，已记 DEBUG 日志）
     */
    public String fetchQuiet(String url) {
        try {
            return fetch(url);
        } catch (RuntimeException e) {
            log.debug("gallery fetch failed, url={}, reason={}", NetUtils.maskUrl(url), e.getMessage());
            return null;
        }
    }
}
