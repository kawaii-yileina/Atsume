package com.elaina.search.utils.http;

import jakarta.servlet.http.HttpServletRequest;

import java.net.URI;
import java.util.Collection;
import java.util.Locale;

/**
 * 网络工具类
 *
 * @author elaina
 */
public final class NetUtils {

    private NetUtils() {
    }

    /**
     * 获取客户端 IP（支持代理转发头，多级取第一个非空）
     */
    public static String getClientIp(HttpServletRequest request) {
        String[] headerNames = {"X-Forwarded-For", "X-Real-IP"};
        for (String header : headerNames) {
            String ip = request.getHeader(header);
            if (ip != null && !ip.isEmpty() && !"unknown".equalsIgnoreCase(ip)) {
                int idx = ip.indexOf(',');
                return idx > 0 ? ip.substring(0, idx).trim() : ip.trim();
            }
        }
        return request.getRemoteAddr();
    }

    /**
     * URL 脱敏：仅保留协议与域名，丢弃 query（关键词不应进日志）
     */
    public static String maskUrl(String url) {
        if (url == null) {
            return "";
        }
        try {
            URI uri = URI.create(url);
            String host = uri.getHost() == null ? "unknown" : uri.getHost();
            return uri.getScheme() + "://" + host;
        } catch (IllegalArgumentException e) {
            return "invalid-url";
        }
    }

    /**
     * 主机白名单匹配：支持 {@code *.example.com} 通配（匹配任意子域，不含裸域）；
     * 其余条目精确匹配（大小写不敏感）。视频站 CDN 子域经常漂移（akua/akam/...），脚本可用通配。
     */
    public static boolean hostAllowed(String host, Collection<String> patterns) {
        if (host == null || host.isBlank() || patterns == null || patterns.isEmpty()) {
            return false;
        }
        String normalized = host.toLowerCase(Locale.ROOT);
        for (String pattern : patterns) {
            if (pattern == null || pattern.isBlank()) {
                continue;
            }
            String entry = pattern.trim().toLowerCase(Locale.ROOT);
            if (entry.startsWith("*.")) {
                String suffix = entry.substring(2);
                if (!suffix.isEmpty() && normalized.endsWith("." + suffix)) {
                    return true;
                }
            } else if (entry.equals(normalized)) {
                return true;
            }
        }
        return false;
    }
}
