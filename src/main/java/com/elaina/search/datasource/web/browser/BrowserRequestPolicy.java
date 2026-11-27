package com.elaina.search.datasource.web.browser;

import java.net.URI;
import java.time.Duration;
import java.util.Locale;

import com.elaina.search.utils.http.SsrfUtils;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

/**
 * 浏览器逐请求拦截策略。
 *
 * Chrome 自己跟随跳转、加载子资源，只校验最终地址属于“事后检查”：请求已经打到内网了。
 * 这里在 CDP Fetch 域暂停每个 http/https 请求，只放行解析后全部为公网地址的目标，
 * 内网、本机、云元数据地址直接失败，从源头堵住盲 SSRF。
 *
 * 解析结果按主机缓存 60 秒：一次页面渲染可能有上百个子资源，逐个做 DNS 会拖慢抓取；
 * 缓存时间足够短，不改变“解析失败或任一地址为内网就拒绝”的语义。
 *
 * @author elaina
 */
final class BrowserRequestPolicy {

    private static final Cache<String, Boolean> HOST_CACHE = Caffeine.newBuilder()
            .maximumSize(512)
            .expireAfterWrite(Duration.ofMinutes(1))
            .build();

    private BrowserRequestPolicy() {
    }

    /**
     * 是否允许该请求继续发出。非 http/https、空地址、非法地址一律拒绝。
     */
    static boolean isAllowedRequest(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        try {
            URI uri = URI.create(url.trim());
            String scheme = uri.getScheme() == null
                    ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!"http".equals(scheme) && !"https".equals(scheme)) {
                return false;
            }
            String host = uri.getHost();
            if (host == null || host.isBlank()) {
                return false;
            }
            String normalized = host.toLowerCase(Locale.ROOT);
            return Boolean.TRUE.equals(HOST_CACHE.get(normalized,
                    key -> SsrfUtils.isPublicAddress(key)));
        } catch (RuntimeException e) {
            return false;
        }
    }
}
