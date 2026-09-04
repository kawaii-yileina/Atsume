package com.elaina.search.manager;

import java.time.Duration;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.google.common.util.concurrent.RateLimiter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 用户级限流管理器（编码要求 §3：爬虫类接口 1 QPS/用户/IP）
 * <p>Guava RateLimiter 按维度懒创建；突发允许 2 个令牌，避免偶发双击误伤。</p>
 *
 * @author elaina
 */
@Component
@Slf4j
public class RateLimiterManager {

    /**
     * 每秒许可数
     */
    private static final double PERMITS_PER_SECOND = 1.0;

    /**
     * 突发许可数
     */
    private static final int BURST_PERMITS = 2;

    private final LoadingCache<String, RateLimiter> limiters = CacheBuilder.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(10))
            .build(new CacheLoader<>() {
                @Override
                public RateLimiter load(String key) {
                    RateLimiter limiter = RateLimiter.create(PERMITS_PER_SECOND);
                    limiter.tryAcquire(); // 预热，避免首个请求被突发额度放大
                    return limiter;
                }
            });

    /**
     * 尝试获取许可，超限抛 42900（不阻塞等待，保证接口 RT 可控）
     *
     * @param dimension 限流维度（用户 id 或 IP）
     * @param action    动作标识（日志用，如 web-search / picture-search）
     */
    public void checkRate(String dimension, String action) {
        RateLimiter limiter = limiters.getUnchecked(dimension);
        if (!limiter.tryAcquire(BURST_PERMITS)) {
            log.warn("rate limited, action={}, dimension={}", action, dimension);
            throw new BusinessException(ErrorCode.TOO_MANY_REQUEST_ERROR);
        }
    }
}
