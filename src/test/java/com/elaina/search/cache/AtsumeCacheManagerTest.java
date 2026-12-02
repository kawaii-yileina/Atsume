package com.elaina.search.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 统一缓存管理器测试：按名取用、定向清理、禁用缓存和容量统计。
 *
 * @author elaina
 */
class AtsumeCacheManagerTest {

    @Test
    @DisplayName("同一名称始终返回同一个缓存实例")
    void should_return_same_cache_instance() {
        AtsumeCacheManager manager = new AtsumeCacheManager();

        assertSame(manager.get(CacheName.WORK_DETAIL), manager.get(CacheName.WORK_DETAIL));
    }

    @Test
    @DisplayName("清空指定缓存不影响其他缓存")
    void should_clear_only_target_cache() {
        AtsumeCacheManager manager = new AtsumeCacheManager();
        TypedCache<String> detail = manager.get(CacheName.WORK_DETAIL);
        TypedCache<String> group = manager.get(CacheName.WORK_SOURCE_GROUP);
        detail.put("k", "detail");
        group.put("k", "group");

        manager.clear(CacheName.WORK_DETAIL);

        assertNull(detail.get("k"));
        assertEquals("group", group.get("k"));
    }

    @Test
    @DisplayName("禁用缓存时每次都会回源")
    void should_always_load_when_cache_disabled() {
        AtsumeCacheManager manager = AtsumeCacheManager.without(CacheName.WORK_DETAIL);
        TypedCache<String> cache = manager.get(CacheName.WORK_DETAIL);
        AtomicInteger loads = new AtomicInteger();

        String first = cache.getOrLoad("k", key -> key + loads.incrementAndGet());
        String second = cache.getOrLoad("k", key -> key + loads.incrementAndGet());

        assertEquals("k1", first);
        assertEquals("k2", second);
        assertEquals(2, loads.get());
        assertFalse(cache.enabled());
    }

    @Test
    @DisplayName("命中缓存后不再回源")
    void should_load_only_once_after_hit() {
        AtsumeCacheManager manager = new AtsumeCacheManager();
        TypedCache<String> cache = manager.get(CacheName.WORK_DETAIL);
        AtomicInteger loads = new AtomicInteger();

        assertEquals("value", cache.getOrLoad("k", key -> "value"));
        assertEquals("value", cache.getOrLoad("k", key -> {
            loads.incrementAndGet();
            return "other";
        }));

        assertEquals(0, loads.get());
    }

    @Test
    @DisplayName("回源返回 null 时不写入缓存")
    void should_not_cache_null_value() {
        AtsumeCacheManager manager = new AtsumeCacheManager();
        TypedCache<String> cache = manager.get(CacheName.WORK_DETAIL);
        AtomicInteger loads = new AtomicInteger();

        assertNull(cache.getOrLoad("k", key -> {
            loads.incrementAndGet();
            return null;
        }));
        assertNull(cache.getOrLoad("k", key -> {
            loads.incrementAndGet();
            return null;
        }));

        assertEquals(2, loads.get());
    }

    @Test
    @DisplayName("未定义的缓存名称直接报错")
    void should_reject_undefined_cache_name() {
        AtsumeCacheManager manager = new AtsumeCacheManager();

        assertThrows(IllegalArgumentException.class, () -> manager.get(null));
    }

    @Test
    @DisplayName("文本权重缓存拒绝非字符串值")
    void should_reject_non_text_value_for_text_cache() {
        AtsumeCacheManager manager = new AtsumeCacheManager();
        TypedCache<Object> cache = manager.get(CacheName.WORK_DETAIL);

        assertThrows(IllegalArgumentException.class, () -> cache.put("k", 123));
    }

    @Test
    @DisplayName("自报权重缓存拒绝未实现 CacheWeighable 的值")
    void should_reject_value_without_weight_for_self_reported_cache() {
        AtsumeCacheManager manager = new AtsumeCacheManager();
        TypedCache<Object> cache = manager.get(CacheName.SCRIPT_RESPONSE);

        assertThrows(IllegalArgumentException.class, () -> cache.put("k", "body"));
    }
}
