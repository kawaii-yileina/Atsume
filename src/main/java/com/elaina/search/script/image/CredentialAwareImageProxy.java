package com.elaina.search.script.image;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.script.ScriptLimits;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.service.egress.EgressHostPolicy;
import com.elaina.search.service.script.ScriptCredentialService;
import com.elaina.search.utils.http.ResponseLimits;
import com.elaina.search.utils.http.egress.EgressRequest;
import com.elaina.search.utils.http.egress.EgressResponse;
import com.elaina.search.utils.http.egress.EgressTransport;
import com.elaina.search.utils.http.egress.OkHttpEgressTransport;
import com.elaina.search.utils.http.policy.UrlMessages;
import com.elaina.search.utils.http.policy.UrlPolicy;
import com.elaina.search.utils.http.policy.UrlRejectedException;
import com.elaina.search.utils.http.policy.UrlSafety;

import org.apache.commons.lang3.StringUtils;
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

    private final EgressHostPolicy egressHostPolicy;

    private final EgressTransport transport;

    public CredentialAwareImageProxy(ScriptProperties properties,
                                     ScriptCredentialService credentialService,
                                     EgressHostPolicy egressHostPolicy) {
        this.properties = properties;
        this.credentialService = credentialService;
        this.egressHostPolicy = egressHostPolicy;
        this.transport = OkHttpEgressTransport.forRequests(
                ScriptLimits.HTTP_TIMEOUT_MILLIS,
                properties.getProxyMode(),
                properties.getProxyHost(),
                properties.getProxyPort(),
                ScriptLimits.PROXY_BYPASS_HOSTS);
    }

    @Override
    public boolean supports(String sourceUrl) {
        if (!properties.isImageProxyEnabled() || StringUtils.isBlank(sourceUrl)) {
            return false;
        }
        try {
            String host = URI.create(sourceUrl).getHost();
            return host != null && ScriptLimits.CREDENTIAL_IMAGE_HOSTS.containsKey(host);
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public boolean supports(String sourceUrl, List<String> imageProxyHosts) {
        if (!properties.isImageProxyEnabled() || StringUtils.isBlank(sourceUrl)) {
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
        return ScriptLimits.IMAGE_PROXY_URL_PREFIX + "/image/proxy?src="
                + URLEncoder.encode(sourceUrl, StandardCharsets.UTF_8);
    }

    @Override
    public String toDisplayUrl(String sourceUrl, List<String> imageProxyHosts) {
        return toDisplayUrlForHosts(sourceUrl, imageProxyHosts, null);
    }

    @Override
    public String toDisplayUrlForHosts(String sourceUrl, List<String> imageProxyHosts,
                                       String sourceName) {
        if (!supports(sourceUrl, imageProxyHosts)) {
            return sourceUrl;
        }
        String host = URI.create(sourceUrl).getHost().toLowerCase();
        String credentialHost = parseImageProxyHosts(imageProxyHosts).get(host);
        return buildDisplayUrl(sourceUrl, credentialHost, host, sourceName);
    }

    @Override
    public String toDisplayUrl(String sourceUrl, String credentialHost) {
        return toDisplayUrl(sourceUrl, credentialHost, null);
    }

    @Override
    public String toDisplayUrl(String sourceUrl, String credentialHost, String sourceName) {
        if (!properties.isImageProxyEnabled() || StringUtils.isBlank(sourceUrl)) {
            return sourceUrl;
        }
        String imageHost;
        try {
            imageHost = URI.create(sourceUrl).getHost();
        } catch (RuntimeException e) {
            return sourceUrl;
        }
        return buildDisplayUrl(sourceUrl, credentialHost, imageHost, sourceName);
    }

    /**
     * 拼代理地址。source 让服务端知道这张图是哪个脚本给的，
     * 代理会按该脚本的 allowedHosts 放行，而不是所有脚本主机的并集。
     */
    private String buildDisplayUrl(String sourceUrl, String credentialHost, String imageHost,
                                   String sourceName) {
        String url = ScriptLimits.IMAGE_PROXY_URL_PREFIX + "/image/proxy?src="
                + URLEncoder.encode(sourceUrl, StandardCharsets.UTF_8);
        if (StringUtils.isNotBlank(credentialHost) && !credentialHost.equalsIgnoreCase(imageHost)) {
            url += "&referer=" + URLEncoder.encode(credentialHost, StandardCharsets.UTF_8);
        }
        if (StringUtils.isNotBlank(sourceName)) {
            url += "&source=" + URLEncoder.encode(sourceName, StandardCharsets.UTF_8);
        }
        return url;
    }

    @Override
    public ImageProxyResult fetch(String sourceUrl) {
        return fetch(sourceUrl, null, null);
    }

    @Override
    public ImageProxyResult fetch(String sourceUrl, String requestedCredentialHost) {
        return fetch(sourceUrl, requestedCredentialHost, null);
    }

    @Override
    public ImageProxyResult fetch(String sourceUrl, String requestedCredentialHost,
                                  String sourceName) {
        ThrowUtils.throwIf(!properties.isImageProxyEnabled(), ErrorCode.OPERATION_ERROR, "图片代理未启用");
        ThrowUtils.throwIf(StringUtils.isBlank(sourceUrl), ErrorCode.PARAMS_ERROR, "图片地址不能为空");

        URI uri;
        try {
            uri = UrlSafety.require(sourceUrl, imagePolicy(sourceName));
        } catch (UrlRejectedException e) {
            throw new BusinessException(e.forbidden()
                    ? ErrorCode.FORBIDDEN_ERROR : ErrorCode.PARAMS_ERROR, e.getMessage());
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);

        // 凭据主机只由受控映射或父子域关系决定，请求参数 referer 不能指定任意站点。
        ImageCredentialResolver.Plan plan = ImageCredentialResolver.resolve(
                host, requestedCredentialHost,
                ScriptLimits.CREDENTIAL_IMAGE_HOSTS.get(host),
                "https".equalsIgnoreCase(uri.getScheme()));
        ThrowUtils.throwIf(plan == null, ErrorCode.PARAMS_ERROR, "图片地址主机非法");
        ThrowUtils.throwIf(!hostAllowed(plan.credentialHost(), sourceName),
                ErrorCode.FORBIDDEN_ERROR, "图片 Referer 主机不在白名单");
        String credential = plan.attachCredential()
                ? credentialService.getCredential(plan.credentialHost()) : null;
        // Referer 同样要过出网白名单；不在白名单时宁可不发，也不把任意字符串当来源页。
        String refererHost = hostAllowed(plan.refererHost(), sourceName)
                ? plan.refererHost() : host;

        Map<String, String> requestHeaders = new LinkedHashMap<>();
        requestHeaders.put("User-Agent", USER_AGENT);
        requestHeaders.put("Accept", "image/*,*/*;q=0.8");
        if (!refererHost.equals(host)) {
            requestHeaders.put("Referer", "https://" + refererHost + "/");
        }
        if (StringUtils.isNotBlank(credential)) {
            requestHeaders.put("Cookie", credential);
        }
        try (EgressResponse response = transport.send(
                new EgressRequest("GET", uri, requestHeaders, null))) {
            ThrowUtils.throwIf(response.status() != 200, ErrorCode.OPERATION_ERROR,
                    "图片拉取失败: HTTP " + response.status());
            // 先按上限读取，绝不把整个响应一次性读进内存
            byte[] body = ResponseLimits.readBytes(response.body(), ScriptLimits.IMAGE_PROXY_MAX_BYTES);
            ThrowUtils.throwIf(body.length == 0, ErrorCode.OPERATION_ERROR, "图片内容为空");
            String contentType = response.header("content-type").split(";")[0].trim().toLowerCase();
            ThrowUtils.throwIf(!IMAGE_CONTENT_TYPES.contains(contentType), ErrorCode.OPERATION_ERROR, "响应不是图片");
            return new ImageProxyResult(body, contentType, StringUtils.isNotBlank(credential));
        } catch (ResponseLimits.ResponseTooLargeException e) {
            log.warn("image proxy rejected oversized image, host={}, limit={}",
                    host, e.limitBytes());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "图片体积超限");
        } catch (IOException e) {
            log.warn("image proxy fetch failed, host={}, reason={}", host, e.getMessage());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "图片拉取失败");
        }
    }

    private boolean hostAllowed(String host, String sourceName) {
        return egressHostPolicy.isAllowed(host, sourceName);
    }

    /**
     * 图片出网策略：和视频代理共用同一份主机白名单，避免两处规则漂移。
     */
    private UrlPolicy imagePolicy(String sourceName) {
        return UrlPolicy.builder(UrlMessages.of("图片地址")
                        .withScheme("仅支持 http/https 图片地址")
                        .withHostNotAllowed("图片主机不在白名单")
                        .withPrivateAddress("图片主机地址非法"))
                .hostRule(host -> egressHostPolicy.isAllowed(host, sourceName))
                .build();
    }

    private Map<String, String> parseImageProxyHosts(List<String> entries) {
        Map<String, String> hosts = new LinkedHashMap<>();
        if (entries == null) {
            return hosts;
        }
        for (String entry : entries) {
            if (StringUtils.isBlank(entry)) {
                continue;
            }
            String[] parts = entry.split("=", 2);
            String imageHost = parts[0].trim().toLowerCase(Locale.ROOT);
            if (imageHost.isEmpty()) {
                continue;
            }
            String credentialHost = parts.length > 1 && StringUtils.isNotBlank(parts[1])
                    ? parts[1].trim().toLowerCase(Locale.ROOT)
                    : ScriptLimits.CREDENTIAL_IMAGE_HOSTS.getOrDefault(imageHost, imageHost);
            hosts.put(imageHost, credentialHost);
        }
        return hosts;
    }
}
