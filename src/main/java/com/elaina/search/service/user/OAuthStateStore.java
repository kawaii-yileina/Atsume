package com.elaina.search.service.user;

import java.time.Duration;
import java.util.UUID;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * GitHub OAuth state 存取，一次一用，防止授权码重放和登录 CSRF。
 *
 * @author elaina
 */
@Component
public class OAuthStateStore {

    private static final String KEY_PREFIX = "nexus:auth:oauth-state:";

    private static final Duration TTL = Duration.ofMinutes(5);

    private final StringRedisTemplate redisTemplate;

    public OAuthStateStore(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public String issue() {
        String state = UUID.randomUUID().toString().replace("-", "");
        redisTemplate.opsForValue().set(KEY_PREFIX + state, "1", TTL);
        return state;
    }

    public boolean consume(String state) {
        if (state == null || state.isBlank()) {
            return false;
        }
        Boolean deleted = redisTemplate.delete(KEY_PREFIX + state);
        return Boolean.TRUE.equals(deleted);
    }
}
