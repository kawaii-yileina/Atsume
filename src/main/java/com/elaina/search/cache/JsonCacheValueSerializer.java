package com.elaina.search.cache;

import com.elaina.search.utils.text.JsonUtils;

/**
 * 基于 JSON 的缓存值序列化实现。
 *
 * @param <V> 缓存值类型
 * @author elaina
 */
public final class JsonCacheValueSerializer<V> implements CacheValueSerializer<V> {

    private final Class<V> type;

    public JsonCacheValueSerializer(Class<V> type) {
        this.type = type;
    }

    @Override
    public String serialize(V value) {
        return JsonUtils.toJson(value);
    }

    @Override
    public V deserialize(String text) {
        return JsonUtils.fromJson(text, type);
    }
}
