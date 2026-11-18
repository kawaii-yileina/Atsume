package com.elaina.search.utils.text;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * URL 规范化工具（搜索质量基建 A4.2）
 *
 * 只用于判断两条结果是否是同一个链接，不用于实际请求地址。
 * 规则：统一小写协议与主机、去掉默认端口与 www 前缀、去掉末尾斜杠、去掉追踪参数、查询参数排序。
 *
 * @author elaina
 */
public final class UrlNormalizer {

    /**
     * 常见追踪参数：不影响页面内容，参与去重会导致重复结果
     */
    private static final Set<String> TRACKING_PARAMS = Set.of(
            "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "utm_id",
            "gclid", "fbclid", "spm", "scm", "ref_src", "ref_url");

    private UrlNormalizer() {
    }

    /**
     * 规范化 URL；非 http/https 或无法解析时返回空串（调用方应视为无效链接）
     */
    public static String normalize(String raw) {
        URI uri = parse(raw);
        if (uri == null) {
            return "";
        }
        String scheme = lower(uri.getScheme());
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            return "";
        }
        String host = lower(uri.getHost());
        if (host == null || host.isBlank()) {
            return "";
        }
        if (host.startsWith("www.")) {
            host = host.substring(4);
        }
        int port = uri.getPort();
        boolean defaultPort = port < 0
                || ("http".equals(scheme) && port == 80)
                || ("https".equals(scheme) && port == 443);

        // 去重键统一用 https：同一页面 http/https 两个入口视为同一条结果
        StringBuilder builder = new StringBuilder("https://").append(host);
        if (!defaultPort) {
            builder.append(':').append(port);
        }
        builder.append(trimTrailingSlash(uri.getRawPath()));
        String query = normalizeQuery(uri.getRawQuery());
        if (!query.isEmpty()) {
            builder.append('?').append(query);
        }
        return builder.toString();
    }

    /**
     * 是否为可访问的 http/https 地址（仅做协议与主机格式校验，不做 DNS 解析）
     */
    public static boolean isHttpUrl(String raw) {
        URI uri = parse(raw);
        if (uri == null) {
            return false;
        }
        String scheme = lower(uri.getScheme());
        return ("http".equals(scheme) || "https".equals(scheme))
                && uri.getHost() != null && !uri.getHost().isBlank();
    }

    /**
     * 宽松解析：爬虫结果里偶有未编码空格，替换后重试一次
     */
    private static URI parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        try {
            return new URI(value);
        } catch (URISyntaxException first) {
            try {
                return new URI(value.replace(" ", "%20"));
            } catch (URISyntaxException second) {
                return null;
            }
        }
    }

    /**
     * 查询参数：剔除追踪参数后按参数名排序，保证参数顺序不影响去重
     */
    private static String normalizeQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return "";
        }
        List<String> kept = new ArrayList<>();
        for (String pair : rawQuery.split("&")) {
            if (pair.isBlank()) {
                continue;
            }
            int eq = pair.indexOf('=');
            String name = eq >= 0 ? pair.substring(0, eq) : pair;
            if (TRACKING_PARAMS.contains(lower(name))) {
                continue;
            }
            kept.add(pair);
        }
        kept.sort(String::compareTo);
        return String.join("&", kept);
    }

    private static String trimTrailingSlash(String path) {
        if (path == null || path.isEmpty()) {
            return "";
        }
        String value = path;
        while (value.length() > 1 && value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    private static String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }
}
