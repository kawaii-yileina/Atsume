package com.elaina.search.cache;

import java.time.Duration;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Weigher;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 业务缓存的统一入口：按 {@link CacheName} 构建、取用和清理缓存。
 *
 * 业务代码不再直接创建 Caffeine 实例，缓存策略集中在 {@link CacheName} 维护。
 * 熔断、限速、DNS、Cookie、会话等基础设施状态缓存不属于业务缓存，仍在各自模块内维护。
 * 命名避开 Spring 的 {@code CacheManager}，防止导入混淆。
 *
 * @author elaina
 */
@Slf4j
@Component
public class AtsumeCacheManager {

    private final Map<CacheName, TypedCache<?>> caches;

    public AtsumeCacheManager() {
        this(Set.of());
    }

    private AtsumeCacheManager(Set<CacheName> disabled) {
        Map<CacheName, TypedCache<?>> built = new EnumMap<>(CacheName.class);
        for (CacheName name : CacheName.values()) {
            built.put(name, build(name, !disabled.contains(name)));
        }
        this.caches = Collections.unmodifiableMap(built);
    }

    /**
     * 构造一个禁用指定缓存的实例，供测试验证未命中时的回源行为。
     */
    public static AtsumeCacheManager without(CacheName... disabled) {
        return new AtsumeCacheManager(Set.of(disabled));
    }

    /**
     * 按名称取缓存。值类型由调用方保证与 {@link CacheName} 的用途一致。
     *
     * @throws IllegalArgumentException 名称未定义时
     */
    @SuppressWarnings("unchecked")
    public <V> TypedCache<V> get(CacheName name) {
        TypedCache<?> cache = caches.get(name);
        if (cache == null) {
            throw new IllegalArgumentException("未定义的缓存：" + name);
        }
        return (TypedCache<V>) cache;
    }

    /**
     * 清空指定缓存。
     */
    public void clear(CacheName name) {
        get(name).clear();
    }

    private TypedCache<?> build(CacheName name, boolean enabled) {
        CachePolicy policy = name.policy();
        Cache<String, Object> cache;
        if (policy.weighted()) {
            cache = Caffeine.newBuilder()
                    .expireAfterWrite(policy.ttl())
                    .maximumWeight(policy.maxWeight())
                    .weigher(weigher(policy.weightMode()))
                    .build();
        } else {
            cache = Caffeine.newBuilder()
                    .expireAfterWrite(policy.ttl())
                    .maximumSize(policy.maxEntries())
                    .build();
        }
        return new TypedCache<>(cache, enabled);
    }

    private Weigher<String, Object> weigher(CachePolicy.WeightMode mode) {
        return switch (mode) {
            case TEXT -> (key, value) -> {
                if (!(value instanceof String text)) {
                    throw new IllegalArgumentException("文本缓存只接受 String 值，实际为 "
                            + value.getClass().getName());
                }
                return byteWeight(key, text.length());
            };
            case SELF_REPORTED -> (key, value) -> {
                if (!(value instanceof CacheWeighable weighable)) {
                    throw new IllegalArgumentException("权重缓存的值必须实现 CacheWeighable，实际为 "
                            + value.getClass().getName());
                }
                return byteWeight(key, weighable.cacheWeight());
            };
            case NONE -> throw new IllegalArgumentException("按权重限制的缓存缺少权重计算方式");
        };
    }

    private int byteWeight(String key, long valueChars) {
        long weight = (key.length() + valueChars) * 2;
        return (int) Math.min(Integer.MAX_VALUE, weight);
    }

    @PostConstruct
    void logPolicies() {
        String summary = caches.keySet().stream()
                .map(name -> name + "=" + describe(name.policy()))
                .collect(Collectors.joining(", "));
        log.info("业务缓存已初始化, caches={}", summary);
    }

    private String describe(CachePolicy policy) {
        String capacity = policy.weighted()
                ? policy.maxWeight() + "字节"
                : policy.maxEntries() + "条";
        return formatTtl(policy.ttl()) + "/" + capacity;
    }

    private String formatTtl(Duration ttl) {
        long seconds = ttl.getSeconds();
        if (seconds % 86_400 == 0) {
            return seconds / 86_400 + "d";
        }
        if (seconds % 3_600 == 0) {
            return seconds / 3_600 + "h";
        }
        if (seconds % 60 == 0) {
            return seconds / 60 + "m";
        }
        return seconds + "s";
    }
}
