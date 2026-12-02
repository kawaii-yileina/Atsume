package com.elaina.search.utils.http;

import jakarta.servlet.http.HttpServletRequest;

import java.net.URI;
import java.util.Collection;
import java.util.Locale;
import java.util.Set;

/**
 * 网络工具类
 *
 * @author elaina
 */
public final class NetUtils {

    /**
     * 查询串里不允许落日志的参数名；其余参数保留短值，便于定位是哪个入口被拒绝。
     */
    private static final Set<String> SENSITIVE_QUERY_KEYS = Set.of(
            "token", "access_token", "api_key", "apikey", "key", "auth", "authorization",
            "password", "passwd", "secret", "sign", "signature", "session", "cookie");

    private static final int QUERY_VALUE_MAX_CHARS = 40;

    private static final int QUERY_MAX_CHARS = 200;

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
     * 查询串脱敏：保留参数名和非敏感参数的短值，敏感参数只保留参数名。
     *
     * 日志与失败信息需要区分 {@code /?s=关键词}、{@code /wp-json/posts?page=2} 这类入口，
     * 但又不能把 API key、token 原样写进日志。
     */
    public static String maskQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return "";
        }
        StringBuilder masked = new StringBuilder();
        for (String pair : rawQuery.split("&")) {
            if (pair.isBlank()) {
                continue;
            }
            if (masked.length() > 0) {
                masked.append('&');
            }
            int equals = pair.indexOf('=');
            String key = equals < 0 ? pair : pair.substring(0, equals);
            String value = equals < 0 ? "" : pair.substring(equals + 1);
            if (SENSITIVE_QUERY_KEYS.contains(key.toLowerCase(Locale.ROOT))) {
                masked.append(key).append("=***");
                continue;
            }
            masked.append(key);
            if (!value.isEmpty()) {
                masked.append('=').append(value.length() > QUERY_VALUE_MAX_CHARS
                        ? value.substring(0, QUERY_VALUE_MAX_CHARS) + "..." : value);
            }
            if (masked.length() > QUERY_MAX_CHARS) {
                return masked.substring(0, QUERY_MAX_CHARS) + "...";
            }
        }
        return masked.toString();
    }

    /**
     * 主机白名单匹配：支持 {@code *.example.com} 通配（匹配任意子域，不含裸域）；
     * 其余条目精确匹配（大小写不敏感）。视频站 CDN 子域经常漂移（akua/akam/...），脚本可用通配。
     *
     * 通配后缀必须是可注册域名：`*.com`、`*.co.uk` 这类公共后缀等于对整片顶级域开放，
     * 会让脚本白名单形同虚设，直接忽略该条目。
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
                if (suffix.isEmpty() || !suffix.contains(".") || isPublicSuffix(suffix)) {
                    continue;
                }
                if (normalized.endsWith("." + suffix)) {
                    return true;
                }
            } else if (entry.equals(normalized)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 常见公共后缀。只覆盖有实际风险的组合，不做完整 PSL：
     * 通配到这些后缀等于允许整个国家/地区域，属于配置错误。
     */
    private static boolean isPublicSuffix(String suffix) {
        return PUBLIC_SUFFIXES.contains(suffix);
    }

    private static final Set<String> PUBLIC_SUFFIXES = Set.of(
            "co.uk", "org.uk", "ac.uk", "gov.uk",
            "com.cn", "net.cn", "org.cn", "gov.cn", "edu.cn", "ac.cn",
            "com.hk", "com.tw", "com.jp", "co.jp", "ne.jp", "or.jp",
            "com.au", "net.au", "org.au", "co.nz", "com.br", "com.mx",
            "co.kr", "co.in", "com.sg", "com.tr", "com.ru");
}
