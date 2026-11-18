package com.elaina.search.manager;

import java.util.List;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/**
 * 基于 Redis 的分布式限流器。
 *
 * 令牌桶按用户/IP + 动作隔离，计数和令牌状态存 Redis，多实例共享。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class RateLimiterManager {

    private static final String KEY_PREFIX = "nexus:rate:";

    private static final long KEY_TTL_MILLIS = 3_600_000L;

    private static final DefaultRedisScript<Long> TOKEN_BUCKET_SCRIPT = new DefaultRedisScript<>(
            """
            local now = tonumber(ARGV[1])
            local rate = tonumber(ARGV[2])
            local burst = tonumber(ARGV[3])
            local ttl = tonumber(ARGV[4])
            local data = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
            local tokens = tonumber(data[1])
            local ts = tonumber(data[2])
            if tokens == nil then
                tokens = burst
                ts = now
            end
            local delta = math.max(0, now - ts)
            tokens = math.min(burst, tokens + delta * rate / 1000.0)
            local allowed = 0
            if tokens >= 1 then
                tokens = tokens - 1
                allowed = 1
            end
            redis.call('HSET', KEYS[1], 'tokens', tostring(tokens), 'ts', tostring(now))
            redis.call('PEXPIRE', KEYS[1], ttl)
            return allowed
            """,
            Long.class);

    private final StringRedisTemplate redisTemplate;

    /**
     * 尝试获取许可，超过速率直接抛出 42900，不做阻塞等待。
     *
     * @param dimension 用户 id 或 IP
     * @param action    接口动作
     * @param perSecond 每秒补充令牌数，小于 1 时仍至少保留 1 个桶容量
     */
    public void checkRate(String dimension, String action, double perSecond) {
        double rate = perSecond > 0 ? perSecond : 1.0;
        String key = KEY_PREFIX + action + ':' + dimension;
        List<String> keys = List.of(key);
        try {
            Long allowed = redisTemplate.execute(TOKEN_BUCKET_SCRIPT, keys,
                    String.valueOf(System.currentTimeMillis()),
                    String.valueOf(rate),
                    String.valueOf(Math.max(1.0, rate)),
                    String.valueOf(KEY_TTL_MILLIS));
            if (allowed == null || allowed == 0L) {
                log.warn("rate limited, action={}, dimension={}", action, dimension);
                throw new BusinessException(ErrorCode.TOO_MANY_REQUEST_ERROR);
            }
        } catch (BusinessException e) {
            throw e;
        } catch (DataAccessException e) {
            log.error("redis rate limiter unavailable, action={}, dimension={}", action, dimension, e);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "限流服务暂不可用，请稍后重试");
        }
    }

    /**
     * 默认 1 QPS。
     */
    public void checkRate(String dimension, String action) {
        checkRate(dimension, action, 1.0);
    }
}
