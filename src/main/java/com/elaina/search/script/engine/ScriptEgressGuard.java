package com.elaina.search.script.engine;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;

import com.elaina.search.config.script.ScriptProperties;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.google.common.util.concurrent.RateLimiter;

/**
 * 脚本出网护栏（A4.1 §9.3 L2）：每主机限速 + 响应缓存
 * 与脚本执行实例无关、由引擎共享，从而对同一主机的所有执行统一限速。
 * 单次执行请求数上限由 {@link ScriptHttpClient} 的实例计数器保证。
 *
 * @author elaina
 */
public class ScriptEgressGuard {

    /**
     * 限速等待上限（毫秒）：拿不到令牌即视为过于频繁
     */
    private static final long RATE_WAIT_MILLIS = 500L;

    private final ScriptProperties properties;

    private final ConcurrentMap<String, RateLimiter> hostLimiters = new ConcurrentHashMap<>();

    private final Cache<String, CachedBody> responseCache;

    public ScriptEgressGuard(ScriptProperties properties) {
        this.properties = properties;
        int ttlSeconds = Math.max(properties.getEgressCacheTtlSeconds(), 0);
        this.responseCache = Caffeine.newBuilder()
                .maximumSize(2000)
                .expireAfterWrite(Duration.ofSeconds(Math.max(ttlSeconds, 1)))
                .build();
    }

    /**
     * 获取主机令牌；超出限速返回 false
     */
    public boolean tryAcquire(String host) {
        double permitsPerSecond = properties.getEgressMaxPerHostPerSecond();
        if (permitsPerSecond <= 0) {
            return true;
        }
        RateLimiter limiter = hostLimiters.computeIfAbsent(host, h -> RateLimiter.create(permitsPerSecond));
        return limiter.tryAcquire(1, RATE_WAIT_MILLIS, TimeUnit.MILLISECONDS);
    }

    public CachedBody getCached(String key) {
        return properties.getEgressCacheTtlSeconds() <= 0 ? null : responseCache.getIfPresent(key);
    }

    public void cache(String key, int status, String body) {
        cache(key, status, body, Map.of());
    }

    public void cache(String key, int status, String body, Map<String, String> headers) {
        if (properties.getEgressCacheTtlSeconds() > 0) {
            responseCache.put(key, new CachedBody(status, body, headers == null ? Map.of() : headers));
        }
    }

    /**
     * 缓存响应（状态 + 体 + 响应头）；脚本分页依赖响应头（如 X-WP-TotalPages），命中缓存时同样返回
     */
    public record CachedBody(int status, String body, Map<String, String> headers) {
    }
}
