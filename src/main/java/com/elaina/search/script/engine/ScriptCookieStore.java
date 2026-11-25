package com.elaina.search.script.engine;

import java.time.Duration;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import org.springframework.stereotype.Component;

/**
 * 人工验证成功后的 Cookie 和 UA 存储，按脚本隔离。
 * 桌面版只在本进程内短期保存，应用退出后自动失效。
 *
 * @author elaina
 */
@Component
public class ScriptCookieStore {

    private static final Duration TTL = Duration.ofMinutes(10);

    private final Cache<String, State> cache = Caffeine.newBuilder()
            .maximumSize(1_000)
            .expireAfterWrite(TTL)
            .build();

    public void save(String source, String cookieHeader, String userAgent) {
        if (cookieHeader == null || cookieHeader.isBlank()) {
            return;
        }
        cache.put(key(source), new State(cookieHeader, userAgent == null ? "" : userAgent));
    }

    public String cookieHeader(String source) {
        State state = cache.getIfPresent(key(source));
        return state == null ? "" : state.cookie();
    }

    public String userAgent(String source) {
        State state = cache.getIfPresent(key(source));
        return state == null ? "" : state.userAgent();
    }

    private String key(String source) {
        return source == null ? "script" : source.replace(":", "_");
    }

    private record State(String cookie, String userAgent) {
    }
}
