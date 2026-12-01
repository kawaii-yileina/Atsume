package com.elaina.search.utils.http;

import java.time.Duration;
import java.util.Locale;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.google.common.net.InternetDomainName;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

/**
 * 按“可注册域名 + 路径段”熔断：某站点刚返回 429/503 后，短时间内暂停继续请求。
 *
 * 同一个域名和子域共用主机级熔断键；站点根路径失败时熔断整个域名，
 * 非根路径失败时只熔断该路径的首段，例如 {@code /wp-json}。
 * 这样某个可选接口被限流时，不会连带停掉同站点的 HTML 页面。
 *
 * @author elaina
 */
@Component
public class HostCircuitBreaker {

    /**
     * 默认熔断时长
     */
    private static final Duration DEFAULT_TTL = Duration.ofMinutes(2);

    /**
     * 默认最多记录的熔断范围；路径级熔断会比主机级多，留出余量
     */
    private static final int DEFAULT_MAX_SCOPES = 512;

    private final Cache<String, Boolean> blockedScopes;

    private final Duration ttl;

    public HostCircuitBreaker() {
        this(DEFAULT_TTL, DEFAULT_MAX_SCOPES);
    }

    public HostCircuitBreaker(Duration ttl, int maxScopes) {
        this.ttl = ttl;
        this.blockedScopes = Caffeine.newBuilder()
                .maximumSize(maxScopes)
                .expireAfterWrite(ttl)
                .build();
    }

    /**
     * 目标地址是否处于熔断状态。传入完整 URL 时会同时检查主机级和路径级熔断。
     */
    public boolean isBlocked(String hostOrUrl) {
        Scope scope = scopeOf(hostOrUrl);
        if (scope == null) {
            return false;
        }
        if (blockedScopes.getIfPresent(scope.hostKey()) != null) {
            return true;
        }
        return scope.pathKey() != null && blockedScopes.getIfPresent(scope.pathKey()) != null;
    }

    /**
     * 主机级熔断是否生效。
     *
     * 沙箱执行前只能按脚本声明的 allowedHosts 检查，用这个方法避免路径级熔断
     * 把整次执行提前短路；具体路径的 429/503 由脚本自己的请求控制处理。
     */
    public boolean isHostBlocked(String hostOrUrl) {
        Scope scope = scopeOf(hostOrUrl);
        return scope != null && blockedScopes.getIfPresent(scope.hostKey()) != null;
    }

    /**
     * 根据响应状态记录熔断；只有 429/503 会触发。
     *
     * 根路径或无路径按主机级记录，非根路径按首段记录。
     */
    public void recordStatus(String hostOrUrl, int status) {
        if (status != 429 && status != 503) {
            return;
        }
        Scope scope = scopeOf(hostOrUrl);
        if (scope == null) {
            return;
        }
        blockedScopes.put(scope.pathKey() == null ? scope.hostKey() : scope.pathKey(),
                Boolean.TRUE);
    }

    /**
     * 返回给用户的暂停说明，区分整站和单个接口。
     */
    public String blockedMessage(String hostOrUrl) {
        Scope scope = scopeOf(hostOrUrl);
        String target = scope == null
                ? StringUtils.defaultIfBlank(hostOrUrl, "目标站点")
                : scope.display();
        return target + " 刚返回 429/503，已暂停请求 " + describeTtl();
    }

    private String describeTtl() {
        long seconds = Math.max(ttl.getSeconds(), 1);
        return seconds % 60 == 0 ? (seconds / 60) + " 分钟" : seconds + " 秒";
    }

    /**
     * 生成熔断范围：根路径/无路径按主机熔断，子路径按首段熔断。
     */
    private Scope scopeOf(String hostOrUrl) {
        String host = hostOf(hostOrUrl);
        if (StringUtils.isBlank(host)) {
            return null;
        }
        String domain = registrableDomain(host);
        String segment = firstPathSegment(hostOrUrl);
        if (segment == null) {
            return new Scope(domain, null, "站点 " + domain);
        }
        return new Scope(domain, domain + "|" + segment,
                "站点 " + domain + " 的 " + segment + " 接口");
    }

    /**
     * 熔断键使用可注册域名，让同一站点的 www、api 等子域一起停手。
     */
    private String registrableDomain(String host) {
        try {
            return InternetDomainName.from(host).topPrivateDomain().toString();
        } catch (IllegalArgumentException | IllegalStateException e) {
            // localhost、单标签内网主机不属于任何公共后缀，topPrivateDomain 会抛
            // IllegalStateException；这类地址直接用主机名做熔断键。
            return host;
        }
    }

    /**
     * 取路径首段作为熔断范围；根路径、空路径或纯主机返回 null。
     *
     * 用字符串截取而不是 URI 解析：关键词路径可能包含未编码中文，
     * URI 会对非法字符抛异常，导致退化成主机级熔断。
     */
    private String firstPathSegment(String hostOrUrl) {
        String value = hostOrUrl == null ? "" : hostOrUrl.trim();
        int scheme = value.indexOf("://");
        if (scheme < 0) {
            return null;
        }
        int pathStart = value.indexOf('/', scheme + 3);
        if (pathStart < 0) {
            return null;
        }
        int end = value.length();
        int query = value.indexOf('?', pathStart);
        if (query >= 0) {
            end = Math.min(end, query);
        }
        int hash = value.indexOf('#', pathStart);
        if (hash >= 0) {
            end = Math.min(end, hash);
        }
        String path = value.substring(pathStart, end);
        if (path.isBlank() || "/".equals(path)) {
            // 带查询串的根路径不是整站首页，例如 /?s=关键词，只熔断该查询入口
            String queryKey = firstQueryKey(value, end);
            return queryKey == null ? null : "/?" + queryKey;
        }
        for (String part : path.split("/")) {
            if (!part.isBlank()) {
                return "/" + part.toLowerCase(Locale.ROOT);
            }
        }
        return null;
    }

    /**
     * 取根路径查询串的第一个参数名，用于区分首页和 /?s=关键词 这类搜索入口。
     */
    private String firstQueryKey(String value, int queryStart) {
        if (queryStart >= value.length() || value.charAt(queryStart) != '?') {
            return null;
        }
        int hash = value.indexOf('#', queryStart + 1);
        int queryEnd = hash < 0 ? value.length() : hash;
        for (String pair : value.substring(queryStart + 1, queryEnd).split("&")) {
            int equals = pair.indexOf('=');
            String key = (equals < 0 ? pair : pair.substring(0, equals)).trim();
            if (!key.isBlank()) {
                return key.toLowerCase(Locale.ROOT);
            }
        }
        return null;
    }

    /**
     * 从主机或 URL 中取主机名；主机字符串可能带端口或用户信息。
     */
    private String hostOf(String hostOrUrl) {
        if (StringUtils.isBlank(hostOrUrl)) {
            return null;
        }
        String value = hostOrUrl.trim();
        String authority = value;
        int scheme = value.indexOf("://");
        if (scheme >= 0) {
            int start = scheme + 3;
            int end = value.length();
            for (char separator : new char[]{'/', '?', '#'}) {
                int index = value.indexOf(separator, start);
                if (index >= 0) {
                    end = Math.min(end, index);
                }
            }
            authority = value.substring(start, end);
        }
        int at = authority.lastIndexOf('@');
        if (at >= 0) {
            authority = authority.substring(at + 1);
        }
        if (authority.startsWith("[")) {
            int close = authority.indexOf(']');
            if (close > 0) {
                return authority.substring(1, close).toLowerCase(Locale.ROOT);
            }
        }
        int colon = authority.lastIndexOf(':');
        if (colon > 0 && authority.indexOf(':') == colon) {
            authority = authority.substring(0, colon);
        }
        return authority.isBlank() ? null : authority.toLowerCase(Locale.ROOT);
    }

    /**
     * 一次熔断的范围。pathKey 为 null 表示主机级熔断。
     */
    private record Scope(String hostKey, String pathKey, String display) {
    }
}
