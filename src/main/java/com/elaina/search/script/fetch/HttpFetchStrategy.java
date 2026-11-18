package com.elaina.search.script.fetch;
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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.search.FetchProperties;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.service.egress.EgressAllowlistService;
import com.elaina.search.utils.http.SsrfUtils;

import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * HTTP 抓取策略（A4.1 §9.1 / §9.3 L2）
 * 安全：默认仅允许脚本白名单域名；allow-any-domain 时允许任意公网站点，但 SSRF 始终拦截内网；
 * 不跟随重定向；体积/超时限制；Content-Type 白名单（拒绝二进制）。
 *
 * @author elaina
 */
@Component
@Slf4j
public class HttpFetchStrategy implements FetchStrategy {

    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36";

    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "application/json", "application/xml", "application/xhtml+xml",
            "application/rss+xml", "application/atom+xml", "application/ld+json");

    private static final Set<String> FORBIDDEN_HEADERS = Set.of(
            "host", "content-length", "connection", "transfer-encoding", "upgrade");

    private final ScriptProperties scriptProperties;

    private final FetchProperties fetchProperties;

    private final HttpClient httpClient;

    private final Set<String> allowedHosts;

    private final EgressAllowlistService egressAllowlist;

    public HttpFetchStrategy(ScriptProperties scriptProperties, FetchProperties fetchProperties) {
        this(scriptProperties, fetchProperties, null);
    }

    @Autowired
    public HttpFetchStrategy(ScriptProperties scriptProperties, FetchProperties fetchProperties,
                             EgressAllowlistService egressAllowlist) {
        this.scriptProperties = scriptProperties;
        this.fetchProperties = fetchProperties;
        this.egressAllowlist = egressAllowlist;
        this.allowedHosts = scriptProperties.getAllowedHosts().stream()
                .map(host -> host.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        HttpClient.Builder builder = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofMillis(fetchProperties.getTimeoutMillis()));
        if (StrUtil.isNotBlank(scriptProperties.getProxyHost()) && scriptProperties.getProxyPort() > 0) {
            builder.proxy(ProxySelector.of(new InetSocketAddress(
                    scriptProperties.getProxyHost(), scriptProperties.getProxyPort())));
        }
        this.httpClient = builder.build();
    }

    @Override
    public String name() {
        return "http";
    }

    @Override
    public boolean supports(String url) {
        if (StrUtil.isBlank(url)) {
            return false;
        }
        try {
            String scheme = URI.create(url).getScheme();
            return scheme != null && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"));
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public FetchResult fetch(String url, Map<String, String> headers) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "URL 非法");
        }
        String host = uri.getHost();
        ThrowUtils.throwIf(host == null, ErrorCode.PARAMS_ERROR, "URL 缺少主机");
        // 域名管控：默认白名单，开启全域抓取后允许任意公网
        if (!fetchProperties.isAllowAnyDomain()) {
            String normalizedHost = host.toLowerCase(Locale.ROOT);
            boolean allowed = allowedHosts.contains(normalizedHost)
                    || (egressAllowlist != null && egressAllowlist.isAllowed(normalizedHost));
            ThrowUtils.throwIf(!allowed,
                    ErrorCode.FORBIDDEN_ERROR, "域名不在抓取白名单: " + host);
        }
        // SSRF 防护：解析后必须为公网
        ThrowUtils.throwIf(!SsrfUtils.isPublicAddress(host), ErrorCode.FORBIDDEN_ERROR, "目标主机地址非法");

        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMillis(fetchProperties.getTimeoutMillis()))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html,application/json,application/xml,*/*;q=0.8")
                .GET();
        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                String name = StrUtil.trim(entry.getKey());
                if (StrUtil.isBlank(name) || FORBIDDEN_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
                    continue;
                }
                if (entry.getValue() != null) {
                    builder.header(name, entry.getValue());
                }
            }
        }
        try {
            HttpResponse<byte[]> response = httpClient.send(builder.build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            String contentType = response.headers().firstValue("content-type").orElse("")
                    .split(";")[0].trim().toLowerCase(Locale.ROOT);
            ThrowUtils.throwIf(response.statusCode() != 200, ErrorCode.OPERATION_ERROR,
                    "抓取失败: HTTP " + response.statusCode());
            ThrowUtils.throwIf(!contentType.isEmpty() && !contentType.startsWith("text/")
                    && !ALLOWED_CONTENT_TYPES.contains(contentType),
                    ErrorCode.OPERATION_ERROR, "响应类型不允许: " + contentType);
            byte[] body = response.body();
            int max = fetchProperties.getMaxBodySize();
            String text = body == null ? "" : new String(
                    body.length > max ? java.util.Arrays.copyOf(body, max) : body, StandardCharsets.UTF_8);
            return new FetchResult(response.statusCode(), contentType, text, uri.toString());
        } catch (IOException e) {
            log.warn("fetch failed, host={}, reason={}", host, e.getMessage());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "抓取失败");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "抓取被中断");
        }
    }
}
