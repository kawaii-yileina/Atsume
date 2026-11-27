package com.elaina.search.script.engine;

import java.time.Duration;
import java.util.Locale;
import java.util.Map;

import com.elaina.search.script.CredentialHosts;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import org.springframework.stereotype.Component;

/**
 * 人工验证成功后的 Cookie 和 UA 存储，按脚本和主机双重隔离。
 *
 * 只按脚本隔离不够：脚本可以声明多个 allowedHosts，验证 Cookie 一旦按脚本名存储，
 * 任何一次 http.get 都会带上它，等于把登录态送给脚本里出现的任意站点。
 * 现在保存时记录验证发生的实际主机，读取时只接受同主机或子域。
 * 桌面版只在本进程内短期保存，应用退出后自动失效。
 *
 * @author elaina
 */
@Component
public class ScriptCookieStore {

    private static final Duration TTL = Duration.ofMinutes(10);

    private static final String KEY_SEPARATOR = "|";

    private final Cache<String, State> cache = Caffeine.newBuilder()
            .maximumSize(1_000)
            .expireAfterWrite(TTL)
            .build();

    /**
     * 保存某个脚本在某个主机上验证得到的 Cookie。
     *
     * @param source       脚本名
     * @param host         验证发生在哪个站点；为空或非法时不保存，避免出现“无主机 Cookie”
     * @param cookieHeader Cookie 头原文
     * @param userAgent    验证时浏览器的 UA，可为空
     */
    public void save(String source, String host, String cookieHeader, String userAgent) {
        if (cookieHeader == null || cookieHeader.isBlank()) {
            return;
        }
        String normalizedHost = CredentialHosts.normalize(host);
        if (normalizedHost == null) {
            return;
        }
        cache.put(key(source, normalizedHost),
                new State(cookieHeader, userAgent == null ? "" : userAgent));
    }

    /**
     * 读取目标主机的验证 Cookie；同主机或父域命中才返回，其它主机返回空串。
     */
    public String cookieHeader(String source, String requestHost) {
        State state = find(source, requestHost);
        return state == null ? "" : state.cookie();
    }

    /**
     * 读取目标主机对应的 UA；没有精确命中时返回空串，由调用方使用默认 UA。
     */
    public String userAgent(String source, String requestHost) {
        State state = find(source, requestHost);
        return state == null ? "" : state.userAgent();
    }

    /**
     * 该脚本任意一次验证保存的 UA，供不区分主机的请求构造使用。
     */
    public String userAgent(String source) {
        String prefix = prefix(source);
        for (Map.Entry<String, State> entry : cache.asMap().entrySet()) {
            if (entry.getKey().startsWith(prefix)) {
                return entry.getValue().userAgent();
            }
        }
        return "";
    }

    /**
     * 缓存隔离后缀：同一脚本匿名状态和登录状态不能共用结果。
     * 只根据已保存的 Cookie 内容生成，不需要额外的用户身份。
     */
    public String sessionSuffix(String source) {
        String prefix = prefix(source);
        StringBuilder cookies = new StringBuilder();
        for (Map.Entry<String, State> entry : cache.asMap().entrySet()) {
            if (entry.getKey().startsWith(prefix)) {
                cookies.append(entry.getValue().cookie());
            }
        }
        return cookies.isEmpty() ? ":anon" : ":c" + cookies.toString().hashCode();
    }

    /**
     * 从精确主机逐级向上找父域，例如 a.b.example.com → b.example.com → example.com。
     */
    private State find(String source, String requestHost) {
        String host = CredentialHosts.normalize(requestHost);
        if (host == null) {
            return null;
        }
        String candidate = host.toLowerCase(Locale.ROOT);
        while (!candidate.isEmpty()) {
            State state = cache.getIfPresent(key(source, candidate));
            if (state != null) {
                return state;
            }
            int dot = candidate.indexOf('.');
            if (dot < 0) {
                return null;
            }
            candidate = candidate.substring(dot + 1);
        }
        return null;
    }

    private String key(String source, String host) {
        return prefix(source) + host;
    }

    private String prefix(String source) {
        String safeSource = source == null ? "script" : source.replace(":", "_");
        return safeSource + KEY_SEPARATOR;
    }

    private record State(String cookie, String userAgent) {
    }
}
