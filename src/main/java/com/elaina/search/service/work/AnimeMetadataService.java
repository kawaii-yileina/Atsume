package com.elaina.search.service.work;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.elaina.search.utils.http.SafeHttpClientFactory;
import com.elaina.search.config.search.AnimeProperties;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.model.vo.animeVO.AnimeCommentVO;
import com.elaina.search.model.vo.animeVO.AnimeMetaVO;
import com.fasterxml.jackson.databind.JsonNode;


import lombok.extern.slf4j.Slf4j;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.dao.DataAccessException;
import com.elaina.search.utils.text.JsonUtils;

/**
 * Bangumi 番剧搜索、元数据与短评。
 *
 * 番剧搜索以 Bangumi 条目的结果和排序为准；播放源只作为详情页的附加资源，
 * 不参与决定番剧条目是否存在。失败时降级为空，不阻塞其他搜索类型。
 *
 * @author elaina
 */
@Service
@Slf4j
public class AnimeMetadataService {

    private static final String BANGUMI_API = "https://api.bgm.tv";

    private static final String BANGUMI_NEXT = "https://next.bgm.tv";

    private static final String CACHE_PREFIX = "nexus:search:anime:meta:";

    private static final String SUBJECT_CACHE_PREFIX = "nexus:search:anime:subject:";

    private static final String SEARCH_CACHE_PREFIX = "nexus:search:anime:search:";

    private static final MediaType JSON = MediaType.get("application/json");

    private final AnimeProperties properties;

    private final OkHttpClient httpClient;

    private final StringRedisTemplate redisTemplate;

    public AnimeMetadataService(AnimeProperties properties, ScriptProperties scriptProperties,
                                StringRedisTemplate redisTemplate) {
        this.properties = properties;
        this.httpClient = SafeHttpClientFactory.create(properties.getMetadataTimeoutMillis(),
                scriptProperties.getProxyHost(), scriptProperties.getProxyPort(),
                scriptProperties.getProxyBypassHosts());
        this.redisTemplate = redisTemplate;
    }

    /**
     * 按 Bangumi 搜索番剧，返回当前页条目和 Bangumi 总数。
     */
    public SearchPage search(String keyword, long page, long pageSize) {
        if (!properties.isMetadataEnabled() || keyword == null || keyword.isBlank()) {
            return SearchPage.empty();
        }
        long safePage = Math.max(1, page);
        long safeSize = Math.min(Math.max(1, pageSize), 20);
        String key = searchKey(keyword, safePage, safeSize);
        SearchPage cached = read(key, SearchPage.class);
        if (cached != null) {
            return cached;
        }
        try {
            JsonNode root = searchSubjects(keyword, safePage, safeSize);
            JsonNode data = root == null ? null : root.path("data");
            List<AnimeMetaVO> items = new ArrayList<>();
            if (data != null && data.isArray()) {
                for (JsonNode item : data) {
                    AnimeMetaVO meta = toMeta(item, List.of());
                    if (meta != null && meta.getBangumiId() != null) {
                        items.add(meta);
                    }
                }
            }
            long total = root == null ? items.size()
                    : Math.max(items.size(), root.path("total").asLong(items.size()));
            SearchPage result = new SearchPage(items, total);
            write(key, result);
            return result;
        } catch (Exception e) {
            log.warn("bangumi search failed, keyword={}, reason={}", mask(keyword), e.toString());
            return SearchPage.empty();
        }
    }

    public AnimeMetaVO getByTitle(String title) {
        if (!properties.isMetadataEnabled() || title == null || title.isBlank()) {
            return null;
        }
        String key = cacheKey(title);
        AnimeMetaVO cached = read(key, AnimeMetaVO.class);
        if (cached != null) {
            return cached;
        }
        AnimeMetaVO meta = loadByTitle(title);
        if (meta != null) {
            write(key, meta);
        }
        return meta;
    }

    public AnimeMetaVO getBySubjectId(long subjectId) {
        if (!properties.isMetadataEnabled() || subjectId <= 0) {
            return null;
        }
        String key = SUBJECT_CACHE_PREFIX + subjectId;
        AnimeMetaVO cached = read(key, AnimeMetaVO.class);
        if (cached != null) {
            return cached;
        }
        AnimeMetaVO meta = loadSubject(subjectId);
        if (meta != null) {
            write(key, meta);
        }
        return meta;
    }

    private AnimeMetaVO loadByTitle(String title) {
        try {
            JsonNode subject = searchSubject(title);
            if (subject == null || subject.path("id").asLong() == 0) {
                return null;
            }
            long id = subject.path("id").asLong();
            AnimeMetaVO detail = loadSubject(id);
            return detail == null ? toMeta(subject, List.of()) : detail;
        } catch (Exception e) {
            log.warn("bangumi metadata failed, title={}, reason={}", mask(title), e.toString());
            return null;
        }
    }

    private AnimeMetaVO loadSubject(long id) {
        try {
            JsonNode detail = getJson(BANGUMI_API + "/v0/subjects/" + id);
            if (detail == null) {
                return null;
            }
            return toMeta(detail, loadComments(id));
        } catch (Exception e) {
            log.warn("bangumi subject failed, subject={}, reason={}", id, e.toString());
            return null;
        }
    }

    private AnimeMetaVO toMeta(JsonNode item, List<AnimeCommentVO> comments) {
        if (item == null || item.path("id").asLong() == 0) {
            return null;
        }
        JsonNode rating = item.path("rating");
        List<String> tags = new ArrayList<>();
        for (JsonNode tag : item.path("tags")) {
            String name = tag.path("name").asText("");
            if (!name.isBlank()) {
                tags.add(name);
            }
            if (tags.size() >= 30) {
                break;
            }
        }
        String nameCn = item.path("name_cn").asText("");
        String name = item.path("name").asText("");
        return AnimeMetaVO.builder()
                .bangumiId(item.path("id").asLong())
                .name(name)
                .nameCn(nameCn)
                .summary(clean(item.path("summary").asText("")))
                .coverUrl(firstNonBlank(item.path("images").path("large").asText(""),
                        item.path("images").path("common").asText(""),
                        item.path("images").path("medium").asText("")))
                .score(rating.path("score").asDouble(0))
                .rank(rating.path("rank").asInt(0))
                .votes(rating.path("total").asInt(0))
                .tags(tags)
                .airDate(item.path("date").asText(""))
                .totalEpisodes(item.path("eps").asInt(0))
                .comments(comments)
                .build();
    }

    private JsonNode searchSubject(String title) throws IOException {
        JsonNode root = searchSubjects(title, 1, 5);
        JsonNode data = root == null ? null : root.path("data");
        if (data == null || !data.isArray() || data.isEmpty()) {
            return null;
        }
        String normalized = normalize(title);
        for (JsonNode item : data) {
            if (normalize(item.path("name_cn").asText("")).equals(normalized)
                    || normalize(item.path("name").asText("")).equals(normalized)) {
                return item;
            }
        }
        return data.get(0);
    }

    private JsonNode searchSubjects(String keyword, long page, long pageSize) throws IOException {
        String body = JsonUtils.toJson(Map.of(
                "keyword", keyword,
                "filter", Map.of("type", List.of(2))));
        long offset = (page - 1) * pageSize;
        Request request = new Request.Builder()
                .url(BANGUMI_API + "/v0/search/subjects?limit=" + pageSize + "&offset=" + offset)
                .header("User-Agent", "NexusSearch/1.0 (self-hosted)")
                .post(RequestBody.create(body, JSON))
                .build();
        return execute(request);
    }

    private List<AnimeCommentVO> loadComments(long subjectId) {
        try {
            JsonNode root = getJson(BANGUMI_NEXT + "/p1/subjects/" + subjectId
                    + "/comments?limit=" + properties.getCommentLimit() + "&offset=0");
            JsonNode list = root == null ? null : root.path("data");
            if (list == null || !list.isArray()) {
                return List.of();
            }
            List<AnimeCommentVO> comments = new ArrayList<>();
            for (JsonNode item : list) {
                comments.add(AnimeCommentVO.builder()
                        .userName(item.path("user").path("nickname").asText(""))
                        .avatarUrl(item.path("user").path("avatar").path("small").asText(""))
                        .rate(item.path("rate").asInt(0))
                        .comment(clean(item.path("comment").asText("")))
                        .updatedAt(item.path("updatedAt").asLong(0))
                        .build());
            }
            return comments;
        } catch (Exception e) {
            log.debug("bangumi comments failed, subject={}, reason={}", subjectId, e.toString());
            return List.of();
        }
    }

    private JsonNode getJson(String url) throws IOException {
        Request request = new Request.Builder()
                .url(url)
                .header("User-Agent", "NexusSearch/1.0 (self-hosted)")
                .get()
                .build();
        return execute(request);
    }

    private JsonNode execute(Request request) throws IOException {
        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                return null;
            }
            return JsonUtils.readTree(response.body().string());
        }
    }

    private <T> T read(String key, Class<T> type) {
        try {
            String json = redisTemplate.opsForValue().get(key);
            return json == null ? null : JsonUtils.fromJson(json, type);
        } catch (DataAccessException e) {
            log.warn("read bangumi cache failed, reason={}", e.getClass().getSimpleName());
            return null;
        }
    }

    private void write(String key, Object value) {
        try {
            redisTemplate.opsForValue().set(key, JsonUtils.toJson(value),
                    Duration.ofSeconds(Math.max(1, properties.getCacheTtlSeconds())));
        } catch (DataAccessException e) {
            log.warn("write bangumi cache failed, reason={}", e.getClass().getSimpleName());
        }
    }

    private String cacheKey(String title) {
        return CACHE_PREFIX + sha256(normalize(title));
    }

    private String searchKey(String keyword, long page, long pageSize) {
        return SEARCH_CACHE_PREFIX + sha256(normalize(keyword) + '|' + page + '|' + pageSize);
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

    private String clean(String value) {
        return value == null ? "" : value.replaceAll("<[^>]+>", " ")
                .replaceAll("\\s+", " ").trim();
    }

    private String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}，。！？、：；（）【】《》·]+", "");
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private String mask(String title) {
        return title.length() <= 2 ? "**" : title.substring(0, 2) + "***";
    }

    public record SearchPage(List<AnimeMetaVO> items, long total) {

        public static SearchPage empty() {
            return new SearchPage(List.of(), 0);
        }
    }
}
