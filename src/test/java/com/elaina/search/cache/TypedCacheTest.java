package com.elaina.search.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.concurrent.atomic.AtomicInteger;

import com.github.benmanes.caffeine.cache.Caffeine;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 缓存句柄测试：读写、移除、空值处理和回源异常。
 *
 * @author elaina
 */
class TypedCacheTest {

    private TypedCache<String> newCache() {
        return new TypedCache<>(Caffeine.newBuilder().build(), true);
    }

    @Test
    @DisplayName("写入后可读，移除后未命中")
    void should_put_and_remove() {
        TypedCache<String> cache = newCache();

        cache.put("k", "v");
        assertEquals("v", cache.get("k"));

        cache.remove("k");
        assertNull(cache.get("k"));
    }

    @Test
    @DisplayName("空值不写入缓存")
    void should_ignore_null_value() {
        TypedCache<String> cache = newCache();

        cache.put("k", null);

        assertNull(cache.get("k"));
    }

    @Test
    @DisplayName("清空后所有键都未命中")
    void should_clear_all_entries() {
        TypedCache<String> cache = newCache();
        cache.put("a", "1");
        cache.put("b", "2");

        cache.clear();

        assertNull(cache.get("a"));
        assertNull(cache.get("b"));
    }

    @Test
    @DisplayName("回源抛异常时不写入缓存，下次仍会回源")
    void should_not_cache_when_loader_fails() {
        TypedCache<String> cache = newCache();
        AtomicInteger loads = new AtomicInteger();

        assertThrows(IllegalStateException.class, () -> cache.getOrLoad("k", key -> {
            loads.incrementAndGet();
            throw new IllegalStateException("源站不可用");
        }));
        assertThrows(IllegalStateException.class, () -> cache.getOrLoad("k", key -> {
            loads.incrementAndGet();
            throw new IllegalStateException("源站不可用");
        }));

        assertEquals(2, loads.get());
    }

    @Test
    @DisplayName("禁用后读写和移除都变成空操作")
    void should_be_noop_when_disabled() {
        TypedCache<String> cache = new TypedCache<>(Caffeine.newBuilder().build(), false);

        cache.put("k", "v");
        assertNull(cache.get("k"));
        cache.remove("k");
        cache.clear();

        assertFalse(cache.enabled());
    }
}
