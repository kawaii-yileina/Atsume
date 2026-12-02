package com.elaina.search.cache;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import com.elaina.search.model.WorkItem;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.vo.work.WorkDetailVO;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

/**
 * 作品详情与来源聚合的本地缓存。
 *
 * 缓存实例和容量策略由 {@link AtsumeCacheManager} 统一管理，这里负责
 * 作品域的缓存键、序列化以及“未命中才回源”的编排。
 *
 * @author elaina
 */
@Slf4j
@Component
public class WorkDetailCache {

    private static final String DETAIL_PREFIX = "atsume:search:work:detail:";

    private static final String SOURCE_GROUP_PREFIX = "atsume:search:work:source:";

    private final TypedCache<String> detailCache;

    private final TypedCache<String> sourceGroupCache;

    private final CacheValueSerializer<WorkDetailVO> detailSerializer =
            new JsonCacheValueSerializer<>(WorkDetailVO.class);

    private final CacheValueSerializer<WorkItem> groupSerializer =
            new JsonCacheValueSerializer<>(WorkItem.class);

    public WorkDetailCache(AtsumeCacheManager cacheManager) {
        this.detailCache = cacheManager.get(CacheName.WORK_DETAIL);
        this.sourceGroupCache = cacheManager.get(CacheName.WORK_SOURCE_GROUP);
    }

    public WorkDetailVO getDetail(String url, SearchContext context) {
        if (StringUtils.isBlank(url)) {
            return null;
        }
        return read(detailCache, DETAIL_PREFIX + key(url, scope(context)), detailSerializer);
    }

    public void putDetail(String url, SearchContext context, WorkDetailVO detail) {
        if (StringUtils.isBlank(url) || detail == null) {
            return;
        }
        write(detailCache, DETAIL_PREFIX + key(url, scope(context)), detail, detailSerializer);
    }

    public void evictDetail(String url, SearchContext context) {
        if (StringUtils.isBlank(url)) {
            return;
        }
        detailCache.remove(DETAIL_PREFIX + key(url, scope(context)));
    }

    /**
     * 未命中时回源加载详情并写入缓存。
     *
     * 读和写使用同一个 URL 作为缓存键，避免“读原始地址、写规范化地址”导致永远不命中；
     * 回源返回 null 时不写入缓存，避免把“这次没查到”固化成永久空结果。
     */
    public WorkDetailVO getOrLoadDetail(String url, SearchContext context,
                                        Supplier<WorkDetailVO> loader) {
        if (StringUtils.isBlank(url)) {
            return loader.get();
        }
        return getOrLoad(detailCache, DETAIL_PREFIX + key(url, scope(context)),
                detailSerializer, loader);
    }

    /**
     * 未命中时回源加载来源聚合结果；回源返回 null 时不写入缓存。
     */
    public WorkItem getOrLoadSourceGroup(String type, String title, SearchContext context,
                                         Supplier<WorkItem> loader) {
        return getOrLoad(sourceGroupCache, SOURCE_GROUP_PREFIX + groupKey(type, title, context),
                groupSerializer, loader);
    }

    /**
     * 基于 Caffeine 的 get-or-load 实现单飞：同一缓存键并发未命中时只有一个线程回源。
     *
     * 缓存值以 JSON 文本保存，序列化失败时用 fallback 保留本次回源结果；
     * 缓存文本损坏（反序列化失败）时删除后重试一次。
     */
    private <T> T getOrLoad(TypedCache<String> cache, String key,
                            CacheValueSerializer<T> serializer, Supplier<T> loader) {
        for (int attempt = 0; attempt < 2; attempt++) {
            AtomicReference<T> uncached = new AtomicReference<>();
            String json = cache.getOrLoad(key, ignored -> serialize(loader, serializer, uncached));
            if (json == null) {
                return uncached.get();
            }
            T decoded = decode(cache, key, json, serializer);
            if (decoded != null) {
                return decoded;
            }
            // decode 发现内容损坏并已删除该键，重试一次回源
        }
        return null;
    }

    private <T> String serialize(Supplier<T> loader, CacheValueSerializer<T> serializer,
                                 AtomicReference<T> uncached) {
        T value = loader.get();
        if (value == null) {
            return null;
        }
        try {
            return serializer.serialize(value);
        } catch (RuntimeException e) {
            // 序列化失败时不写缓存，但本次请求仍返回回源结果
            uncached.set(value);
            log.warn("write work cache failed, reason={}", e.getClass().getSimpleName());
            return null;
        }
    }

    private <T> T read(TypedCache<String> cache, String key, CacheValueSerializer<T> serializer) {
        return decode(cache, key, cache.get(key), serializer);
    }

    private <T> T decode(TypedCache<String> cache, String key, String json,
                         CacheValueSerializer<T> serializer) {
        if (json == null) {
            return null;
        }
        try {
            return serializer.deserialize(json);
        } catch (RuntimeException e) {
            // 缓存内容损坏时直接丢弃，下一次请求会回源重建
            cache.remove(key);
            log.warn("read work cache failed, reason={}", e.getClass().getSimpleName());
            return null;
        }
    }

    private <T> void write(TypedCache<String> cache, String key, T value,
                           CacheValueSerializer<T> serializer) {
        try {
            cache.put(key, serializer.serialize(value));
        } catch (RuntimeException e) {
            log.warn("write work cache failed, reason={}", e.getClass().getSimpleName());
        }
    }

    private String groupKey(String type, String title, SearchContext context) {
        String canonical = (type == null ? "" : type.toLowerCase(Locale.ROOT))
                + '|' + (title == null ? "" : title.trim().toLowerCase(Locale.ROOT))
                + '|' + scope(context);
        return sha256(canonical);
    }

    private String key(String url, String scope) {
        return sha256(scope + '|' + url);
    }

    private String scope(SearchContext context) {
        // 桌面版只有一个本机使用者，缓存使用 local 作用域。
        return "local";
    }

    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
