package com.elaina.search.cache;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

import com.elaina.search.model.WorkItem;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.vo.work.WorkDetailVO;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 作品详情与来源聚合的本地缓存。
 *
 * 缓存实例和容量策略由 {@link AtsumeCacheManager} 统一管理，这里只负责
 * 作品域的缓存键和序列化，不再直接创建 Caffeine。
 *
 * @author elaina
 */
@Slf4j
@Component
public class WorkDetailCache {

    private static final String DETAIL_PREFIX = "atsume:search:work:detail:";

    private static final String GROUP_PREFIX = "atsume:search:work:group:";

    private static final String SOURCE_GROUP_PREFIX = "atsume:search:work:source:";

    private final TypedCache<String> detailCache;

    private final TypedCache<String> groupCache;

    private final TypedCache<String> sourceGroupCache;

    private final CacheValueSerializer<WorkDetailVO> detailSerializer =
            new JsonCacheValueSerializer<>(WorkDetailVO.class);

    private final CacheValueSerializer<WorkItem> groupSerializer =
            new JsonCacheValueSerializer<>(WorkItem.class);

    public WorkDetailCache(AtsumeCacheManager cacheManager) {
        this.detailCache = cacheManager.get(CacheName.WORK_DETAIL);
        this.groupCache = cacheManager.get(CacheName.WORK_GROUP);
        this.sourceGroupCache = cacheManager.get(CacheName.WORK_SOURCE_GROUP);
    }

    public WorkDetailVO getDetail(String url, SearchContext context) {
        if (url == null || url.isBlank()) {
            return null;
        }
        return read(detailCache, DETAIL_PREFIX + key(url, scope(context)), detailSerializer);
    }

    public void putDetail(String url, SearchContext context, WorkDetailVO detail) {
        if (url == null || url.isBlank() || detail == null) {
            return;
        }
        write(detailCache, DETAIL_PREFIX + key(url, scope(context)), detail, detailSerializer);
    }

    public void evictDetail(String url, SearchContext context) {
        if (url == null || url.isBlank()) {
            return;
        }
        detailCache.remove(DETAIL_PREFIX + key(url, scope(context)));
    }

    public WorkItem getGroup(String type, String title, SearchContext context) {
        return read(groupCache, GROUP_PREFIX + groupKey(type, title, context), groupSerializer);
    }

    public void putGroup(String type, String title, SearchContext context, WorkItem item) {
        if (item != null) {
            write(groupCache, GROUP_PREFIX + groupKey(type, title, context), item, groupSerializer);
        }
    }

    public WorkItem getSourceGroup(String type, String title, SearchContext context) {
        return read(sourceGroupCache, SOURCE_GROUP_PREFIX + groupKey(type, title, context),
                groupSerializer);
    }

    public void putSourceGroup(String type, String title, SearchContext context, WorkItem item) {
        if (item != null) {
            write(sourceGroupCache, SOURCE_GROUP_PREFIX + groupKey(type, title, context),
                    item, groupSerializer);
        }
    }

    private <T> T read(TypedCache<String> cache, String key, CacheValueSerializer<T> serializer) {
        String json = cache.get(key);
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
