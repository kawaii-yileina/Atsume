package com.elaina.search.cache;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;

import com.elaina.search.config.search.WorkProperties;
import com.elaina.search.model.WorkItem;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.vo.work.WorkDetailVO;
import com.elaina.search.utils.text.JsonUtils;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 作品详情与来源聚合的本地缓存。
 * 桌面版只有一个进程，使用进程内 Caffeine 缓存。
 *
 * @author elaina
 */
@Slf4j
@Component
public class WorkDetailCache {

    private static final String DETAIL_PREFIX = "atsume:search:work:detail:";

    private static final String GROUP_PREFIX = "atsume:search:work:group:";

    private static final String SOURCE_GROUP_PREFIX = "atsume:search:work:source:";

    private final Cache<String, String> detailCache;

    private final Cache<String, String> groupCache;

    private final Cache<String, String> sourceGroupCache;

    /**
     * 三个缓存的近似内存上限（按字符数 * 2 估算）。
     * 只按条数限界时，单条详情 JSON 可能很大，累计会超过 160MB 的堆。
     */
    private static final long DETAIL_CACHE_MAX_WEIGHT = 12L * 1024 * 1024;

    private static final long GROUP_CACHE_MAX_WEIGHT = 4L * 1024 * 1024;

    private static final long SOURCE_GROUP_CACHE_MAX_WEIGHT = 4L * 1024 * 1024;

    public WorkDetailCache(WorkProperties properties) {
        this.detailCache = buildCache(properties.getDetailCacheTtlSeconds(), DETAIL_CACHE_MAX_WEIGHT);
        this.groupCache = buildCache(properties.getGroupCacheTtlSeconds(), GROUP_CACHE_MAX_WEIGHT);
        this.sourceGroupCache = buildCache(properties.getSourceCacheTtlSeconds(),
                SOURCE_GROUP_CACHE_MAX_WEIGHT);
    }

    public WorkDetailVO getDetail(String url, SearchContext context) {
        if (url == null || url.isBlank()) {
            return null;
        }
        return read(detailCache, DETAIL_PREFIX + key(url, scope(context)), WorkDetailVO.class);
    }

    public void putDetail(String url, SearchContext context, WorkDetailVO detail) {
        if (url == null || url.isBlank() || detail == null) {
            return;
        }
        write(detailCache, DETAIL_PREFIX + key(url, scope(context)), detail);
    }

    public void evictDetail(String url, SearchContext context) {
        if (url == null || url.isBlank()) {
            return;
        }
        detailCache.invalidate(DETAIL_PREFIX + key(url, scope(context)));
    }

    public WorkItem getGroup(String type, String title, SearchContext context) {
        return read(groupCache, GROUP_PREFIX + groupKey(type, title, context), WorkItem.class);
    }

    public void putGroup(String type, String title, SearchContext context, WorkItem item) {
        if (item != null) {
            write(groupCache, GROUP_PREFIX + groupKey(type, title, context), item);
        }
    }

    public WorkItem getSourceGroup(String type, String title, SearchContext context) {
        return read(sourceGroupCache, SOURCE_GROUP_PREFIX + groupKey(type, title, context), WorkItem.class);
    }

    public void putSourceGroup(String type, String title, SearchContext context, WorkItem item) {
        if (item != null) {
            write(sourceGroupCache, SOURCE_GROUP_PREFIX + groupKey(type, title, context), item);
        }
    }

    private Cache<String, String> buildCache(long ttlSeconds, long maxWeight) {
        return Caffeine.<String, String>newBuilder()
                .maximumWeight(maxWeight)
                .weigher((String key, String value) -> (int) Math.min(Integer.MAX_VALUE,
                        (long) (key.length() + value.length()) * 2))
                .expireAfterWrite(Duration.ofSeconds(Math.max(1, ttlSeconds)))
                .build();
    }

    private <T> T read(Cache<String, String> cache, String key, Class<T> type) {
        String json = cache.getIfPresent(key);
        if (json == null) {
            return null;
        }
        try {
            return JsonUtils.fromJson(json, type);
        } catch (RuntimeException e) {
            // 缓存内容损坏时直接丢弃，下一次请求会回源重建
            cache.invalidate(key);
            log.warn("read work cache failed, reason={}", e.getClass().getSimpleName());
            return null;
        }
    }

    private void write(Cache<String, String> cache, String key, Object value) {
        try {
            cache.put(key, JsonUtils.toJson(value));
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
