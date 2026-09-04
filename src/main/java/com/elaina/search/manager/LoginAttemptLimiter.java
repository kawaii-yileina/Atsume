package com.elaina.search.manager;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;

import org.springframework.stereotype.Component;

/**
 * 登录防爆破限流器：按 ip+账号 维度滑动计数，超过阈值冷却
 *
 * @author elaina
 */
@Component
public class LoginAttemptLimiter {

    private static final int MAX_ATTEMPTS = 5;
    private static final Duration WINDOW = Duration.ofMinutes(1);

    private final Cache<String, AtomicInteger> attemptCache = CacheBuilder.newBuilder()
            .expireAfterWrite(WINDOW)
            .build();

    /**
     * 是否允许尝试登录
     */
    public boolean allow(String ip, String account) {
        AtomicInteger counter = attemptCache.getIfPresent(key(ip, account));
        return counter == null || counter.get() < MAX_ATTEMPTS;
    }

    /**
     * 记录一次失败尝试
     */
    public void recordFailure(String ip, String account) {
        String cacheKey = key(ip, account);
        AtomicInteger counter = attemptCache.getIfPresent(cacheKey);
        if (counter == null) {
            counter = new AtomicInteger(0);
            attemptCache.put(cacheKey, counter);
        }
        counter.incrementAndGet();
    }

    /**
     * 登录成功后清除计数
     */
    public void clear(String ip, String account) {
        attemptCache.invalidate(key(ip, account));
    }

    private String key(String ip, String account) {
        return ip + ":" + account;
    }
}
