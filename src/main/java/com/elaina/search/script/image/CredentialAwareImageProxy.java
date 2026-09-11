package com.elaina.search.script.image;

import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.ScriptProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.service.ScriptCredentialService;

import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 凭据感知图片代理（A4.1 §9.8）：按"看图人"自己的凭据注入 Cookie/Referer
 * <p>安全：主机白名单（杜绝开放代理）+ SSRF 解析后私网拦截 + 不跟随重定向 + 体积上限；
 * 携带凭据的响应 Cache-Control: private。</p>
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

    private final HttpClient httpClient;

    public CredentialAwareImageProxy(ScriptProperties properties, ScriptCredentialService credentialService) {
        this.properties = properties;
        this.credentialService = credentialService;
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
    public String toDisplayUrl(String sourceUrl) {
        if (!supports(sourceUrl)) {
            return sourceUrl;
        }
        return properties.getImageProxyUrlPrefix() + "/image/proxy?src="
                + URLEncoder.encode(sourceUrl, StandardCharsets.UTF_8);
    }

    @Override
    public ImageProxyResult fetch(String sourceUrl, Long viewerUserId) {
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
        // SSRF 防护一：主机必须在脚本出网白名单内（杜绝开放代理）
        ThrowUtils.throwIf(!properties.getAllowedHosts().contains(host), ErrorCode.FORBIDDEN_ERROR, "图片主机不在白名单");
        // SSRF 防护二：解析后地址必须为公网
        ThrowUtils.throwIf(!isPublicAddress(host), ErrorCode.FORBIDDEN_ERROR, "图片主机地址非法");

        String credentialHost = properties.getCredentialImageHosts().getOrDefault(host, host);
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

    /**
     * 解析后地址必须全部为公网地址（拒绝环回/私网/链路本地/多播/ULA/元数据地址）
     */
    private boolean isPublicAddress(String host) {
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            for (InetAddress address : addresses) {
                if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                        || address.isSiteLocalAddress() || address.isMulticastAddress()) {
                    return false;
                }
                if (address instanceof Inet6Address ipv6) {
                    byte[] bytes = ipv6.getAddress();
                    // IPv6 唯一本地地址 fc00::/7
                    if ((bytes[0] & 0xFE) == 0xFC) {
                        return false;
                    }
                }
            }
            return addresses.length > 0;
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
