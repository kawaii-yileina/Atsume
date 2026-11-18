package com.elaina.search.script.image;
import com.elaina.search.model.entity.user.User;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.service.egress.EgressAllowlistService;
import com.elaina.search.service.script.ScriptCredentialService;
import com.elaina.search.utils.http.SsrfUtils;

import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 凭据感知图片代理（A4.1 §9.8）：按"看图人"自己的凭据注入 Cookie/Referer
 * 安全：主机白名单（杜绝开放代理）+ SSRF 解析后私网拦截 + 不跟随重定向 + 体积上限；
 * 携带凭据的响应 Cache-Control: private。
 *
 * @author elaina
 */
@Component
@Slf4j
public class CredentialAwareImageProxy implements ImageProxy {

    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36";

    private static final Set<String> IMAGE_CONTENT_TYPES =
            Set.of("image/jpeg", "image/png", "image/webp", "image/gif", "image/avif", "image/bmp");

    private final ScriptProperties properties;

    private final ScriptCredentialService credentialService;

    private final ScriptRegistry scriptRegistry;

    private final EgressAllowlistService egressAllowlist;

    private final HttpClient httpClient;

    public CredentialAwareImageProxy(ScriptProperties properties,
                                     ScriptCredentialService credentialService,
                                     ScriptRegistry scriptRegistry,
                                     EgressAllowlistService egressAllowlist) {
        this.properties = properties;
        this.credentialService = credentialService;
        this.scriptRegistry = scriptRegistry;
        this.egressAllowlist = egressAllowlist;
        HttpClient.Builder builder = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofMillis(properties.getHttpTimeoutMillis()));
        if (StrUtil.isNotBlank(properties.getProxyHost()) && properties.getProxyPort() > 0) {
            builder.proxy(ProxySelector.of(
                    new InetSocketAddress(properties.getProxyHost(), properties.getProxyPort())));
        }
        this.httpClient = builder.build();
    }

    @Override
    public boolean supports(String sourceUrl) {
        if (!properties.isImageProxyEnabled() || StrUtil.isBlank(sourceUrl)) {
            return false;
        }
        try {
            String host = URI.create(sourceUrl).getHost();
            return host != null && properties.getCredentialImageHosts().containsKey(host);
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public boolean supports(String sourceUrl, List<String> imageProxyHosts) {
        if (!properties.isImageProxyEnabled() || StrUtil.isBlank(sourceUrl)) {
            return false;
        }
        try {
            String host = URI.create(sourceUrl).getHost();
            return host != null && parseImageProxyHosts(imageProxyHosts).containsKey(host.toLowerCase());
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public String toDisplayUrl(String sourceUrl) {
        if (!supports(sourceUrl)) {
            return sourceUrl;
        }
        return properties.getImageProxyUrlPrefix() + "/image/proxy?src="
                + URLEncoder.encode(sourceUrl, StandardCharsets.UTF_8);
    }

    @Override
    public String toDisplayUrl(String sourceUrl, List<String> imageProxyHosts) {
        if (!supports(sourceUrl, imageProxyHosts)) {
            return sourceUrl;
        }
        String host = URI.create(sourceUrl).getHost().toLowerCase();
        String credentialHost = parseImageProxyHosts(imageProxyHosts).get(host);
        String url = properties.getImageProxyUrlPrefix() + "/image/proxy?src="
                + URLEncoder.encode(sourceUrl, StandardCharsets.UTF_8);
        if (StrUtil.isNotBlank(credentialHost) && !credentialHost.equals(host)) {
            url += "&referer=" + URLEncoder.encode(credentialHost, StandardCharsets.UTF_8);
        }
        return url;
    }

    @Override
    public String toDisplayUrl(String sourceUrl, String credentialHost) {
        if (!properties.isImageProxyEnabled() || StrUtil.isBlank(sourceUrl)) {
            return sourceUrl;
        }
        String url = properties.getImageProxyUrlPrefix() + "/image/proxy?src="
                + URLEncoder.encode(sourceUrl, StandardCharsets.UTF_8);
        String imageHost;
        try {
            imageHost = URI.create(sourceUrl).getHost();
        } catch (RuntimeException e) {
            return sourceUrl;
        }
        if (StrUtil.isNotBlank(credentialHost) && !credentialHost.equalsIgnoreCase(imageHost)) {
            url += "&referer=" + URLEncoder.encode(credentialHost, StandardCharsets.UTF_8);
        }
        return url;
    }

    @Override
    public ImageProxyResult fetch(String sourceUrl, Long viewerUserId) {
        return fetch(sourceUrl, viewerUserId, null);
    }

    @Override
    public ImageProxyResult fetch(String sourceUrl, Long viewerUserId, String requestedCredentialHost) {
        ThrowUtils.throwIf(!properties.isImageProxyEnabled(), ErrorCode.OPERATION_ERROR, "图片代理未启用");
        ThrowUtils.throwIf(StrUtil.isBlank(sourceUrl), ErrorCode.PARAMS_ERROR, "图片地址不能为空");

        URI uri;
        try {
            uri = URI.create(sourceUrl);
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "图片地址非法");
        }
        String scheme = uri.getScheme();
        ThrowUtils.throwIf(scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https")),
                ErrorCode.PARAMS_ERROR, "仅支持 http/https 图片地址");
        String host = uri.getHost();
        ThrowUtils.throwIf(host == null, ErrorCode.PARAMS_ERROR, "图片地址缺少主机");
        // 出网范围：全局白名单、管理员实时白名单，或任一已装脚本声明的站点。
        ThrowUtils.throwIf(!hostAllowed(host), ErrorCode.FORBIDDEN_ERROR, "图片主机不在白名单");
        // SSRF 防护二：解析后地址必须为公网
        ThrowUtils.throwIf(!SsrfUtils.isPublicAddress(host), ErrorCode.FORBIDDEN_ERROR, "图片主机地址非法");

        String credentialHost = StrUtil.isBlank(requestedCredentialHost)
                ? properties.getCredentialImageHosts().getOrDefault(host, host)
                : requestedCredentialHost.trim().toLowerCase(Locale.ROOT);
        ThrowUtils.throwIf(!hostAllowed(credentialHost),
                ErrorCode.FORBIDDEN_ERROR, "图片 Referer 主机不在白名单");
        String credential = viewerUserId == null ? null
                : credentialService.getCredential(viewerUserId, credentialHost);

        try {
            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofMillis(properties.getHttpTimeoutMillis()))
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "image/*,*/*;q=0.8")
                    .GET();
            if (!credentialHost.equals(host)) {
                requestBuilder.header("Referer", "https://" + credentialHost + "/");
            }
            if (StrUtil.isNotBlank(credential)) {
                requestBuilder.header("Cookie", credential);
            }
            HttpResponse<byte[]> response = httpClient.send(requestBuilder.build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            ThrowUtils.throwIf(response.statusCode() != 200, ErrorCode.OPERATION_ERROR,
                    "图片拉取失败: HTTP " + response.statusCode());
            byte[] body = response.body();
            ThrowUtils.throwIf(body == null || body.length == 0, ErrorCode.OPERATION_ERROR, "图片内容为空");
            ThrowUtils.throwIf(body.length > properties.getImageProxyMaxBytes(), ErrorCode.OPERATION_ERROR, "图片体积超限");
            String contentType = response.headers().firstValue("content-type").orElse("").split(";")[0].trim().toLowerCase();
            ThrowUtils.throwIf(!IMAGE_CONTENT_TYPES.contains(contentType), ErrorCode.OPERATION_ERROR, "响应不是图片");
            return new ImageProxyResult(body, contentType, StrUtil.isNotBlank(credential));
        } catch (IOException e) {
            log.warn("image proxy fetch failed, host={}, reason={}", host, e.getMessage());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "图片拉取失败");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "图片拉取被中断");
        }
    }

    private boolean hostAllowed(String host) {
        if (host == null || host.isBlank()) {
            return false;
        }
        String normalized = host.toLowerCase(Locale.ROOT);
        if (properties.getAllowedHosts().stream()
                .anyMatch(item -> normalized.equalsIgnoreCase(item))) {
            return true;
        }
        if (egressAllowlist != null && egressAllowlist.isAllowed(normalized)) {
            return true;
        }
        if (scriptRegistry == null) {
            return false;
        }
        for (ScriptDefinition definition : scriptRegistry.getDefinitions()) {
            if (definition.meta() == null) {
                continue;
            }
            List<String> hosts = definition.meta().getAllowedHosts();
            if (hosts != null && hosts.stream().anyMatch(item -> normalized.equalsIgnoreCase(item))) {
                return true;
            }
            if (parseImageProxyHosts(definition.meta().getImageProxyHosts()).containsKey(normalized)) {
                return true;
            }
        }
        return false;
    }

    private Map<String, String> parseImageProxyHosts(List<String> entries) {
        Map<String, String> hosts = new LinkedHashMap<>();
        if (entries == null) {
            return hosts;
        }
        for (String entry : entries) {
            if (StrUtil.isBlank(entry)) {
                continue;
            }
            String[] parts = entry.split("=", 2);
            String imageHost = parts[0].trim().toLowerCase(Locale.ROOT);
            if (imageHost.isEmpty()) {
                continue;
            }
            String credentialHost = parts.length > 1 && StrUtil.isNotBlank(parts[1])
                    ? parts[1].trim().toLowerCase(Locale.ROOT)
                    : properties.getCredentialImageHosts().getOrDefault(imageHost, imageHost);
            hosts.put(imageHost, credentialHost);
        }
        return hosts;
    }
}
