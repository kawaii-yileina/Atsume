package com.elaina.search.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 缓存策略校验：容量二选一、TTL 必须大于 0、权重模式必须与容量匹配。
 *
 * @author elaina
 */
class CachePolicyTest {

    @Test
    @DisplayName("按条数限制的缓存不声明权重")
    void should_create_entry_policy() {
        CachePolicy policy = CachePolicy.entries(Duration.ofMinutes(10), 500);

        assertFalse(policy.weighted());
        assertEquals(500, policy.maxEntries());
    }

    @Test
    @DisplayName("按权重限制的缓存声明权重计算方式")
    void should_create_weighted_policy() {
        CachePolicy policy = CachePolicy.weighted(Duration.ofDays(1), 1024,
                CachePolicy.WeightMode.TEXT);

        assertTrue(policy.weighted());
        assertEquals(1024, policy.maxWeight());
    }

    @Test
    @DisplayName("TTL 必须大于 0")
    void should_reject_zero_ttl() {
        assertThrows(IllegalArgumentException.class,
                () -> CachePolicy.entries(Duration.ZERO, 10));
        assertThrows(IllegalArgumentException.class,
                () -> CachePolicy.entries(Duration.ofSeconds(-1), 10));
    }

    @Test
    @DisplayName("容量不能同时按条数和权重限制")
    void should_reject_both_capacities() {
        assertThrows(IllegalArgumentException.class,
                () -> new CachePolicy(Duration.ofMinutes(1), 10, 1024,
                        CachePolicy.WeightMode.TEXT));
    }

    @Test
    @DisplayName("按条数限制时不能声明权重计算方式")
    void should_reject_weight_mode_on_entry_policy() {
        assertThrows(IllegalArgumentException.class,
                () -> new CachePolicy(Duration.ofMinutes(1), 10, 0,
                        CachePolicy.WeightMode.TEXT));
    }

    @Test
    @DisplayName("按权重限制时必须声明权重计算方式")
    void should_reject_weighted_policy_without_mode() {
        assertThrows(IllegalArgumentException.class,
                () -> new CachePolicy(Duration.ofMinutes(1), 0, 1024,
                        CachePolicy.WeightMode.NONE));
    }

    @Test
    @DisplayName("必须至少声明一种容量")
    void should_reject_empty_capacity() {
        assertThrows(IllegalArgumentException.class,
                () -> new CachePolicy(Duration.ofMinutes(1), 0, 0,
                        CachePolicy.WeightMode.NONE));
    }
}
