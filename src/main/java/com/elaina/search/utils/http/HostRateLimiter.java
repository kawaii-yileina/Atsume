package com.elaina.search.utils.http;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.google.common.util.concurrent.RateLimiter;

/**
 * 按主机限速的令牌桶。
 *
 * 脚本沙箱和 AI 侦查工具各自持有实例，但使用同一套限速实现与参数，
 * 每个主机一个 {@link RateLimiter}：超出速率的请求短暂等待，等不到就拒绝。
 *
 * @author elaina
 */
public final class HostRateLimiter {

    /**
     * 超出速率时默认最多等待的毫秒数。
     */
    public static final long DEFAULT_WAIT_MILLIS = 500L;

    /**
     * 默认缓存的主机数量上限。
     */
    public static final int DEFAULT_MAX_HOSTS = 512;

    private final double permitsPerSecond;

    private final long waitMillis;

    private final Cache<String, RateLimiter> limiters;

    /**
     * @param permitsPerSecond 每秒允许的请求数；小于等于 0 表示不限速
     * @param waitMillis       超出速率时最多等待的毫秒数
     * @param maxHosts         缓存的主机数量上限
     */
    public HostRateLimiter(double permitsPerSecond, long waitMillis, int maxHosts) {
        this(permitsPerSecond, waitMillis, maxHosts, Duration.ofMinutes(10));
    }

    public HostRateLimiter(double permitsPerSecond, long waitMillis, int maxHosts,
                           Duration expireAfterAccess) {
        this.permitsPerSecond = permitsPerSecond;
        this.waitMillis = Math.max(waitMillis, 0L);
        this.limiters = Caffeine.newBuilder()
                .maximumSize(Math.max(maxHosts, 1))
                .expireAfterAccess(expireAfterAccess)
                .build();
    }

    /**
     * 尝试占用一个请求额度。
     *
     * @param host 目标主机；为空时不做限速
     * @return 拿到额度返回 true；被限速返回 false
     */
    public boolean tryAcquire(String host) {
        if (!Double.isFinite(permitsPerSecond) || permitsPerSecond <= 0) {
            return true;
        }
        // 主机为空通常是 URL 非法；这类请求很快会失败，但仍给它们一个共享额度，
        // 避免“解析不出主机”成为绕过限速的缺口。
        String key = host == null || host.isBlank() ? "" : host;
        RateLimiter limiter = limiters.get(key, ignored -> RateLimiter.create(permitsPerSecond));
        return limiter != null && limiter.tryAcquire(1, waitMillis, TimeUnit.MILLISECONDS);
    }
}
