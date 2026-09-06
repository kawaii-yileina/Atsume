package com.elaina.search.utils;

import jakarta.servlet.http.HttpServletRequest;

import java.net.URI;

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
}
