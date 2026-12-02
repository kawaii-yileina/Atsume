package com.elaina.search.cache;

/**
 * 缓存值的序列化与还原。
 *
 * 需要把对象转成文本再缓存时使用，避免在缓存读写处重复拼接序列化逻辑。
 *
 * @param <V> 缓存值类型
 * @author elaina
 */
public interface CacheValueSerializer<V> {

    /**
     * 把对象转成可缓存的文本。
     */
    String serialize(V value);

    /**
     * 把缓存文本还原成对象；文本损坏时抛出运行时异常。
     */
    V deserialize(String text);
}
