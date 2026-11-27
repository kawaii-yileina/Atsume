package com.elaina.search.datasource.web.browser;

import java.net.URI;
import java.util.Locale;

import com.elaina.search.utils.http.SsrfUtils;

/**
 * 浏览器最终地址校验。
 *
 * 静态 HTTP 客户端可以逐跳校验重定向，但 Chrome 自己跟随 302 / 前端跳转，
 * 初始 URL 通过校验不代表最终页面还在公网。现在请求发出前已有
 * {@link BrowserRequestPolicy} 逐请求拦截，这里再做一次最终地址校验作为兜底：
 * 任何本机、内网、链路本地页面都不会把 DOM 交给脚本。
 *
 * @author elaina
 */
final class BrowserUrlGuard {

    private BrowserUrlGuard() {
    }

    /**
     * 最终地址必须是 http/https 且解析后全部为公网地址。
     */
    static boolean isSafeFinalUrl(String url) {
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
            return host != null && !host.isBlank() && SsrfUtils.isPublicAddress(host);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * 日志里只保留主机名，避免把完整内网地址写进日志。
     */
    static String safeHost(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        try {
            String host = URI.create(url.trim()).getHost();
            return host == null ? "" : host;
        } catch (RuntimeException e) {
            return "";
        }
    }
}
