package com.elaina.search.cache;

import java.util.function.Function;

import com.github.benmanes.caffeine.cache.Cache;

/**
 * 一个有值类型的业务缓存句柄。
 *
 * 业务层只通过它读写缓存，不直接依赖 Caffeine，也不自行决定 TTL 和容量。
 *
 * @param <V> 缓存值类型
 * @author elaina
 */
public final class TypedCache<V> {

    private final Cache<String, V> cache;

    private final boolean enabled;

    TypedCache(Cache<String, V> cache, boolean enabled) {
        this.cache = cache;
        this.enabled = enabled;
    }

    /**
     * 读取缓存；未命中返回 null。
     */
    public V get(String key) {
        return enabled ? cache.getIfPresent(key) : null;
    }

    /**
     * 未命中时回源并写入缓存。回源抛异常时不会写入，异常原样抛给调用方。
     */
    public V getOrLoad(String key, Function<String, V> loader) {
        if (!enabled) {
            return loader.apply(key);
        }
        return cache.get(key, loader);
    }

    /**
     * 写入缓存；值为 null 时不写入。
     */
    public void put(String key, V value) {
        if (enabled && value != null) {
            cache.put(key, value);
        }
    }

    /**
     * 移除单个键，缓存内容损坏时使用。
     */
    public void remove(String key) {
        if (enabled) {
            cache.invalidate(key);
        }
    }

    /**
     * 清空当前缓存。
     */
    public void clear() {
        cache.invalidateAll();
    }

    public boolean enabled() {
        return enabled;
    }
}
