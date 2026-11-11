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
 * 用户级限流管理器
 * <p>Guava RateLimiter 按维度+速率懒创建；每请求消耗 1 个许可，
 * 非阻塞 tryAcquire，超限直接 42900（保证接口 RT 可控）。</p>
 *
 * 实现注意：RateLimiter 创建初期无存储许可，若一次 tryAcquire 多个许可会
 * 导致"首次请求必拒"，因此固定每次消耗 1 个许可，用速率控制强度。
 *
 * @author elaina
 */
@Component
@Slf4j
public class RateLimiterManager {

    private final LoadingCache<String, RateLimiter> limiters = CacheBuilder.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(10))
            .build(new CacheLoader<>() {
                @Override
                public RateLimiter load(String key) {
                    // key 格式：dimension:rate
                    double rate = Double.parseDouble(key.substring(key.lastIndexOf(':') + 1));
                    return RateLimiter.create(rate);
                }
            });

    /**
     * 尝试获取许可，超限抛 42900（不阻塞等待）
     *
     * @param dimension 限流维度（用户 id 或 IP）
     * @param action    动作标识（日志用，如 agent-chat / web-search）
     * @param perSecond 每秒允许次数
     */
    public void checkRate(String dimension, String action, double perSecond) {
        // 限流键带上 action：不同接口使用独立令牌桶，避免相互抢占额度
        RateLimiter limiter = limiters.getUnchecked(dimension + ":" + action + ":" + perSecond);
        if (!limiter.tryAcquire()) {
            log.warn("rate limited, action={}, dimension={}", action, dimension);
            throw new BusinessException(ErrorCode.TOO_MANY_REQUEST_ERROR);
        }
    }

    /**
     * 默认速率 1 QPS（爬虫类接口）
     */
    public void checkRate(String dimension, String action) {
        checkRate(dimension, action, 1.0);
    }
}
