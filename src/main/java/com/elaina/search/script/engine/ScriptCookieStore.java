package com.elaina.search.script.engine;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import com.elaina.search.utils.text.JsonUtils;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 人工验证成功后的 Cookie 和 UA 存储，按用户和脚本隔离，写入 Redis。
 *
 * @author elaina
 */
@Component
public class ScriptCookieStore {

    private static final String KEY_PREFIX = "nexus:search:script:cookie:";

    private static final Duration TTL = Duration.ofMinutes(10);

    private final StringRedisTemplate redisTemplate;

    public ScriptCookieStore(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void save(String source, Long userId, String cookieHeader, String userAgent) {
        if (cookieHeader == null || cookieHeader.isBlank()) {
            return;
        }
        Map<String, String> value = new HashMap<>();
        value.put("cookie", cookieHeader);
        value.put("userAgent", userAgent == null ? "" : userAgent);
        redisTemplate.opsForValue().set(key(source, userId), JsonUtils.toJson(value), TTL);
    }

    public String cookieHeader(String source, Long userId) {
        State state = read(source, userId);
        return state == null ? "" : state.cookie();
    }

    public String userAgent(String source, Long userId) {
        State state = read(source, userId);
        return state == null ? "" : state.userAgent();
    }

    private State read(String source, Long userId) {
        String json = redisTemplate.opsForValue().get(key(source, userId));
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            Map<String, Object> map = JsonUtils.toMap(json, String.class, Object.class);
            return new State(String.valueOf(map.getOrDefault("cookie", "")),
                    String.valueOf(map.getOrDefault("userAgent", "")));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String key(String source, Long userId) {
        String safeSource = source == null ? "script" : source.replace(":", "_");
        return KEY_PREFIX + (userId == null ? "anon" : String.valueOf(userId)) + ':' + safeSource;
    }

    private record State(String cookie, String userAgent) {
    }
}
