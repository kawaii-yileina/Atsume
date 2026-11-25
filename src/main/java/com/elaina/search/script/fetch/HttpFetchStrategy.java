package com.elaina.search.script.fetch;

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
import com.elaina.search.utils.http.SafeHttpClientFactory;
import com.elaina.search.utils.http.policy.UrlMessages;
import com.elaina.search.utils.http.policy.UrlPolicy;
import com.elaina.search.utils.http.policy.UrlRejectedException;
import com.elaina.search.utils.http.policy.UrlSafety;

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
        this(scriptProperties, fetchProperties, egressAllowlist, null);
    }

    /**
     * 包内可见的测试构造器：允许注入 HttpClient，避免拒绝路径测试真的出网。
     * 生产环境由上面的构造器统一构建带代理的客户端。
     */
    HttpFetchStrategy(ScriptProperties scriptProperties, FetchProperties fetchProperties,
                      EgressAllowlistService egressAllowlist, HttpClient httpClient) {
        this.scriptProperties = scriptProperties;
        this.fetchProperties = fetchProperties;
        this.egressAllowlist = egressAllowlist;
        this.allowedHosts = scriptProperties.getAllowedHosts().stream()
                .map(host -> host.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        this.httpClient = httpClient == null ? buildHttpClient() : httpClient;
    }

    /**
     * 抓取地址校验：走统一的安全组件，规则差异全部收在 {@link #fetchPolicy()}。
     */
    private URI requireFetchUrl(String url) {
        try {
            return UrlSafety.require(url, fetchPolicy());
        } catch (UrlRejectedException e) {
            throw new BusinessException(e.forbidden()
                    ? ErrorCode.FORBIDDEN_ERROR : ErrorCode.PARAMS_ERROR, e.getMessage());
        }
    }

    /**
     * 抓取策略：默认只允许静态白名单和实时白名单；开启全域抓取后跳过域名限制，
     * 但 SSRF 检查始终保留。
     */
    private UrlPolicy fetchPolicy() {
        return UrlPolicy.builder(UrlMessages.of("URL")
                        .withMalformed("URL 非法")
                        .withMissingHost("URL 缺少主机")
                        .withHostNotAllowed("域名不在抓取白名单: {host}")
                        .withPrivateAddress("目标主机地址非法"))
                .hostRule(this::fetchHostAllowed)
                .build();
    }

    private boolean fetchHostAllowed(String host) {
        if (fetchProperties.isAllowAnyDomain()) {
            return true;
        }
        return allowedHosts.contains(host)
                || (egressAllowlist != null && egressAllowlist.isAllowed(host));
    }

    private HttpClient buildHttpClient() {
        HttpClient.Builder builder = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofMillis(fetchProperties.getTimeoutMillis()));
        builder.proxy(SafeHttpClientFactory.selector(
                scriptProperties.getProxyMode(),
                scriptProperties.getProxyHost(),
                scriptProperties.getProxyPort(),
                scriptProperties.getProxyBypassHosts()));
        return builder.build();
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
        return execute(url, "GET", null, headers);
    }

    @Override
    public FetchResult post(String url, String body, Map<String, String> headers) {
        return execute(url, "POST", body == null ? "" : body, headers);
    }

    /**
     * GET 与 POST 共用同一套白名单、SSRF、体积和超时校验。
     *
     * @param method      GET / POST
     * @param requestBody POST 请求体；GET 时忽略
     */
    private FetchResult execute(String url, String method, String requestBody,
                                Map<String, String> headers) {
        URI uri = requireFetchUrl(url);
        String host = uri.getHost();

        byte[] requestBytes = requestBody == null ? null
                : requestBody.getBytes(StandardCharsets.UTF_8);
        int max = fetchProperties.getMaxBodySize();
        ThrowUtils.throwIf(requestBytes != null && requestBytes.length > max,
                ErrorCode.PARAMS_ERROR, "请求体超过上限");

        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMillis(fetchProperties.getTimeoutMillis()))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html,application/json,application/xml,*/*;q=0.8");
        boolean hasContentType = false;
        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                String name = StrUtil.trim(entry.getKey());
                if (StrUtil.isBlank(name) || FORBIDDEN_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
                    continue;
                }
                if (entry.getValue() != null && !entry.getValue().isBlank()) {
                    if ("content-type".equalsIgnoreCase(name)) {
                        hasContentType = true;
                    }
                    builder.header(name, entry.getValue());
                }
            }
        }
        if ("POST".equals(method)) {
            if (!hasContentType) {
                builder.header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            }
            builder.POST(HttpRequest.BodyPublishers.ofByteArray(
                    requestBytes == null ? new byte[0] : requestBytes));
        } else {
            builder.GET();
        }
        try {
            HttpResponse<byte[]> response = httpClient.send(builder.build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            String contentType = response.headers().firstValue("content-type").orElse("")
                    .split(";")[0].trim().toLowerCase(Locale.ROOT);
            ThrowUtils.throwIf(response.statusCode() < 200 || response.statusCode() >= 300,
                    ErrorCode.OPERATION_ERROR, "抓取失败: HTTP " + response.statusCode());
            ThrowUtils.throwIf(!contentType.isEmpty() && !contentType.startsWith("text/")
                    && !ALLOWED_CONTENT_TYPES.contains(contentType),
                    ErrorCode.OPERATION_ERROR, "响应类型不允许: " + contentType);
            byte[] body = response.body();
            String text = body == null ? "" : new String(
                    body.length > max ? java.util.Arrays.copyOf(body, max) : body,
                    StandardCharsets.UTF_8);
            return new FetchResult(response.statusCode(), contentType, text, uri.toString());
        } catch (IOException e) {
            log.warn("fetch failed, method={}, host={}, reason={}", method, host, e.getMessage());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "抓取失败");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "抓取被中断");
        }
    }
}
