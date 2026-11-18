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

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 作品详情与来源聚合的 Redis 共享缓存。
 *
 * @author elaina
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WorkDetailCache {

    private static final String DETAIL_PREFIX = "nexus:search:work:detail:";

    private static final String GROUP_PREFIX = "nexus:search:work:group:";

    private static final String SOURCE_GROUP_PREFIX = "nexus:search:work:source:";

    private final StringRedisTemplate redisTemplate;

    private final WorkProperties properties;

    public WorkDetailVO getDetail(String url, SearchContext context) {
        if (url == null || url.isBlank()) {
            return null;
        }
        return read(DETAIL_PREFIX + key(url, scope(context)), WorkDetailVO.class);
    }

    public void putDetail(String url, SearchContext context, WorkDetailVO detail) {
        if (url == null || url.isBlank() || detail == null) {
            return;
        }
        write(DETAIL_PREFIX + key(url, scope(context)), detail,
                properties.getDetailCacheTtlSeconds());
    }

    public void evictDetail(String url, SearchContext context) {
        if (url == null || url.isBlank()) {
            return;
        }
        try {
            redisTemplate.delete(DETAIL_PREFIX + key(url, scope(context)));
        } catch (DataAccessException e) {
            log.warn("evict work detail cache failed, reason={}", e.getClass().getSimpleName());
        }
    }

    public WorkItem getGroup(String type, String title, SearchContext context) {
        return read(GROUP_PREFIX + groupKey(type, title, context), WorkItem.class);
    }

    public void putGroup(String type, String title, SearchContext context, WorkItem item) {
        if (item != null) {
            write(GROUP_PREFIX + groupKey(type, title, context), item,
                    properties.getGroupCacheTtlSeconds());
        }
    }

    public WorkItem getSourceGroup(String type, String title, SearchContext context) {
        return read(SOURCE_GROUP_PREFIX + groupKey(type, title, context), WorkItem.class);
    }

    public void putSourceGroup(String type, String title, SearchContext context, WorkItem item) {
        if (item != null) {
            write(SOURCE_GROUP_PREFIX + groupKey(type, title, context), item,
                    properties.getSourceCacheTtlSeconds());
        }
    }

    private <T> T read(String key, Class<T> type) {
        try {
            String json = redisTemplate.opsForValue().get(key);
            return json == null ? null : JsonUtils.fromJson(json, type);
        } catch (DataAccessException e) {
            log.warn("read work cache failed, reason={}", e.getClass().getSimpleName());
            return null;
        }
    }

    private void write(String key, Object value, long ttlSeconds) {
        try {
            redisTemplate.opsForValue().set(key, JsonUtils.toJson(value),
                    Duration.ofSeconds(Math.max(1, ttlSeconds)));
        } catch (DataAccessException e) {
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
        if (context == null || context.isAnonymous()) {
            return "anon";
        }
        return "u:" + context.userId() + ':' + context.admin();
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
