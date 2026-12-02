package com.elaina.search.cache;

import java.time.Duration;

/**
 * 单个业务缓存的时间与容量策略。
 *
 * 容量只能二选一：按条数限制，或按估算字节数限制。按权重限制时，
 * 需要同时声明权重计算方式，避免每个业务类各写一套估算逻辑。
 *
 * @param ttl        写入后过期时间
 * @param maxEntries 最大条数；按条数限制时使用
 * @param maxWeight  最大估算字节数；按权重限制时使用
 * @param weightMode 单条缓存值的权重计算方式
 * @author elaina
 */
public record CachePolicy(Duration ttl, long maxEntries, long maxWeight, WeightMode weightMode) {

    public CachePolicy {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("缓存 TTL 必须大于 0");
        }
        if (maxEntries <= 0 && maxWeight <= 0) {
            throw new IllegalArgumentException("缓存容量必须大于 0");
        }
        if (maxEntries > 0 && maxWeight > 0) {
            throw new IllegalArgumentException("缓存容量只能按条数或权重二选一");
        }
        if (maxEntries > 0 && weightMode != WeightMode.NONE) {
            throw new IllegalArgumentException("按条数限制的缓存不能声明权重计算方式");
        }
        if (maxWeight > 0 && weightMode == WeightMode.NONE) {
            throw new IllegalArgumentException("按权重限制的缓存必须声明权重计算方式");
        }
    }

    /**
     * 按条数限制容量。
     */
    public static CachePolicy entries(Duration ttl, long maxEntries) {
        return new CachePolicy(ttl, maxEntries, 0, WeightMode.NONE);
    }

    /**
     * 按估算字节数限制容量。
     */
    public static CachePolicy weighted(Duration ttl, long maxWeight, WeightMode weightMode) {
        return new CachePolicy(ttl, 0, maxWeight, weightMode);
    }

    public boolean weighted() {
        return maxWeight > 0;
    }

    /**
     * 缓存值权重的计算方式。
     */
    public enum WeightMode {

        /**
         * 不按权重限制。
         */
        NONE,

        /**
         * 缓存值是文本，按字符数估算。
         */
        TEXT,

        /**
         * 缓存值实现 {@link CacheWeighable}，由值自己报告字符数。
         */
        SELF_REPORTED
    }
}
