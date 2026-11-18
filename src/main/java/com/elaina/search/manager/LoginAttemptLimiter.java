package com.elaina.search.manager;

import java.time.Duration;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 登录失败计数，使用 Redis 共享，避免多实例下暴力尝试绕过。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class LoginAttemptLimiter {

    private static final int MAX_ATTEMPTS = 5;

    private static final Duration WINDOW = Duration.ofMinutes(1);

    private static final String KEY_PREFIX = "nexus:login:attempt:";

    private final StringRedisTemplate redisTemplate;

    public boolean allow(String ip, String account) {
        try {
            String value = redisTemplate.opsForValue().get(key(ip, account));
            return value == null || Integer.parseInt(value) < MAX_ATTEMPTS;
        } catch (DataAccessException e) {
            log.error("redis login limiter unavailable", e);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "登录风控服务暂不可用");
        }
    }

    public void recordFailure(String ip, String account) {
        String key = key(ip, account);
        try {
            Long count = redisTemplate.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redisTemplate.expire(key, WINDOW);
            }
        } catch (DataAccessException e) {
            log.error("redis login failure counter unavailable", e);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "登录风控服务暂不可用");
        }
    }

    public void clear(String ip, String account) {
        try {
            redisTemplate.delete(key(ip, account));
        } catch (DataAccessException e) {
            log.warn("clear login attempt failed", e);
        }
    }

    private String key(String ip, String account) {
        return KEY_PREFIX + (ip == null ? "" : ip) + ':' + (account == null ? "" : account);
    }
}
