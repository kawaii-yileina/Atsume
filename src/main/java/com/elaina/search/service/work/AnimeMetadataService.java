package com.elaina.search.service.work;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.elaina.search.exception.BusinessException;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.cache.AtsumeCacheManager;
import com.elaina.search.cache.CacheName;
import com.elaina.search.cache.CacheValueSerializer;
import com.elaina.search.cache.JsonCacheValueSerializer;
import com.elaina.search.cache.TypedCache;
import com.elaina.search.config.search.AnimeProperties;
import com.elaina.search.config.search.limits.AnimeLimits;
import com.elaina.search.config.search.AnimeProperties;
import com.elaina.search.config.script.ScriptLimits;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.model.vo.animeVO.AnimeCharacterVO;
import com.elaina.search.model.vo.animeVO.AnimeCommentPageVO;
import com.elaina.search.model.vo.animeVO.AnimeCommentVO;
import com.elaina.search.model.vo.animeVO.AnimeMetaVO;
import com.elaina.search.model.vo.animeVO.AnimeTagVO;
import com.elaina.search.utils.http.BangumiEndpointResolver;
import com.elaina.search.utils.http.ResponseLimits;
import com.elaina.search.utils.http.SafeHttpClientFactory;
import com.elaina.search.utils.text.JsonUtils;
import com.fasterxml.jackson.databind.JsonNode;

import lombok.extern.slf4j.Slf4j;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

/**
 * Bangumi 番剧搜索、元数据、吐槽与角色。
 *
 * 番剧搜索以 Bangumi 条目的结果和排序为准；播放源只作为详情页的附加资源，
 * 不参与决定番剧条目是否存在。元数据失败时降级为空，不阻塞其他搜索类型；
 * 吐槽和角色是用户主动打开的补充内容，失败时返回可读错误让页面重试。
 *
 * @author elaina
 */
@Service
@Slf4j
public class AnimeMetadataService {

    private static final String CACHE_PREFIX = "atsume:search:anime:meta:";

    private static final String SUBJECT_CACHE_PREFIX = "atsume:search:anime:subject:";

    private static final String SEARCH_CACHE_PREFIX = "atsume:search:anime:search:";

    private static final String TAG_SEARCH_CACHE_PREFIX = "atsume:search:anime:tag:";

    private static final String COMMENT_CACHE_PREFIX = "atsume:search:anime:comments:";

    private static final String CHARACTER_CACHE_PREFIX = "atsume:search:anime:characters:";

    private static final MediaType JSON = MediaType.get("application/json");

    /**
     * 单次 Bangumi 响应上限：镜像站可能返回异常大的 JSON，
     * 无上限读入会直接打爆 160MB 的堆。
     */
    private static final int BANGUMI_MAX_BYTES = 2 * 1024 * 1024;

    private static final String USER_AGENT = "Atsume/1.0 (self-hosted)";

    private static final String BANGUMI_UNAVAILABLE =
            "无法连接 Bangumi，请检查网络、代理或镜像设置后重试。";

    private static final int MAX_TAGS = 30;

    private static final int RATING_BUCKETS = 10;

    private final AnimeProperties properties;

    private final OkHttpClient httpClient;

    private final BangumiEndpointResolver endpointResolver;

    /**
     * 搜索与条目元数据变化慢，按天缓存。
     */
    private final TypedCache<String> cache;

    /**
     * 吐槽按页缓存；翻页结果不能和元数据混用，否则一次详情加载就会把几十页评论都带出来。
     */
    private final TypedCache<String> commentCache;

    private final TypedCache<String> characterCache;

    private static final CacheValueSerializer<SearchPage> SEARCH_SERIALIZER =
            new JsonCacheValueSerializer<>(SearchPage.class);

    private static final CacheValueSerializer<AnimeMetaVO> META_SERIALIZER =
            new JsonCacheValueSerializer<>(AnimeMetaVO.class);

    private static final CacheValueSerializer<AnimeCommentPageVO> COMMENT_SERIALIZER =
            new JsonCacheValueSerializer<>(AnimeCommentPageVO.class);

    public AnimeMetadataService(AnimeProperties properties, ScriptProperties scriptProperties,
                                BangumiEndpointResolver endpointResolver,
                                AtsumeCacheManager cacheManager) {
        this.properties = properties;
        this.endpointResolver = endpointResolver;
        this.httpClient = SafeHttpClientFactory.create(AnimeLimits.METADATA_TIMEOUT_MILLIS,
                scriptProperties.getProxyMode(),
                scriptProperties.getProxyHost(), scriptProperties.getProxyPort(),
                ScriptLimits.PROXY_BYPASS_HOSTS);
        this.cache = cacheManager.get(CacheName.ANIME_METADATA);
        this.commentCache = cacheManager.get(CacheName.ANIME_COMMENT);
        this.characterCache = cacheManager.get(CacheName.ANIME_CHARACTER);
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
        SearchPage cached = read(cache, key, SEARCH_SERIALIZER);
        if (cached != null) {
            return cached;
        }
        try {
            JsonNode root = searchSubjects(keyword, List.of(), safePage, safeSize);
            SearchPage result = toSearchPage(root);
            write(cache, key, result, SEARCH_SERIALIZER);
            return result;
        } catch (Exception e) {
            log.warn("bangumi search failed, keyword={}, reason={}", mask(keyword), e.toString());
            return SearchPage.empty();
        }
    }

    /**
     * 按标签搜索番剧，对应 Bangumi 的 `filter.tag` 条件，而不是把标签当关键字。
     *
     * 标签搜索和关键字搜索共用同一份结果缓存，但缓存键带上标签和分页，
     * 避免用户从详情页点标签后拿到之前关键字搜索的旧结果。
     */
    public SearchPage searchByTag(List<String> tags, long page, long pageSize) {
        List<String> normalizedTags = normalizeTags(tags);
        if (!properties.isMetadataEnabled() || normalizedTags.isEmpty()) {
            return SearchPage.empty();
        }
        long safePage = Math.max(1, page);
        long safeSize = Math.min(Math.max(1, pageSize), 20);
        String key = TAG_SEARCH_CACHE_PREFIX
                + sha256(String.join("|", normalizedTags) + '|' + safePage + '|' + safeSize);
        SearchPage cached = read(cache, key, SEARCH_SERIALIZER);
        if (cached != null) {
            return cached;
        }
        try {
            JsonNode root = searchSubjects("", normalizedTags, safePage, safeSize);
            SearchPage result = toSearchPage(root);
            write(cache, key, result, SEARCH_SERIALIZER);
            return result;
        } catch (Exception e) {
            log.warn("bangumi tag search failed, tags={}, reason={}", normalizedTags, e.toString());
            return SearchPage.empty();
        }
    }

    /** 把 Bangumi 搜索响应转成当前页条目和总数，关键字与标签搜索共用。 */
    private SearchPage toSearchPage(JsonNode root) {
        List<AnimeMetaVO> items = new ArrayList<>();
        if (root == null) {
            return SearchPage.empty();
        }
        JsonNode data = root.path("data");
        if (data != null && data.isArray()) {
            for (JsonNode item : data) {
                AnimeMetaVO meta = toMeta(item);
                if (meta != null && meta.getBangumiId() != null) {
                    items.add(meta);
                }
            }
        }
        long total = Math.max(items.size(), root.path("total").asLong(items.size()));
        return new SearchPage(items, total);
    }

    /** 标签去空、去重并限制数量，避免把整页标签拼进请求体。 */
    private List<String> normalizeTags(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return List.of();
        }
        return tags.stream()
                .filter(tag -> tag != null && !tag.isBlank())
                .map(String::trim)
                .distinct()
                .limit(5)
                .toList();
    }

    public AnimeMetaVO getByTitle(String title) {
        if (!properties.isMetadataEnabled() || title == null || title.isBlank()) {
            return null;
        }
        String key = cacheKey(title);
        AnimeMetaVO cached = read(cache, key, META_SERIALIZER);
        if (cached != null) {
            return cached;
        }
        AnimeMetaVO meta = loadByTitle(title);
        if (meta != null) {
            write(cache, key, meta, META_SERIALIZER);
        }
        return meta;
    }

    public AnimeMetaVO getBySubjectId(long subjectId) {
        if (!properties.isMetadataEnabled() || subjectId <= 0) {
            return null;
        }
        String key = SUBJECT_CACHE_PREFIX + subjectId;
        AnimeMetaVO cached = read(cache, key, META_SERIALIZER);
        if (cached != null) {
            return cached;
        }
        AnimeMetaVO meta = loadSubject(subjectId);
        if (meta != null) {
            write(cache, key, meta, META_SERIALIZER);
        }
        return meta;
    }

    /**
     * 取一页吐槽。偏移和条数都由前端控制，后端只负责限制上限和去重。
     *
     * @throws BusinessException 网络失败或 Bangumi 返回不可解析的数据
     */
    public AnimeCommentPageVO getComments(long subjectId, int offset, int limit) {
        if (subjectId <= 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "缺少有效的 Bangumi 条目编号");
        }
        int safeOffset = Math.max(0, offset);
        int safeLimit = Math.min(Math.max(1, limit), Math.max(1, AnimeLimits.COMMENT_MAX_LIMIT));
        String key = COMMENT_CACHE_PREFIX + subjectId + ':' + safeOffset + ':' + safeLimit;
        AnimeCommentPageVO cached = read(commentCache, key, COMMENT_SERIALIZER);
        if (cached != null) {
            return cached;
        }
        try {
            JsonNode root = getJson(endpointResolver.next("/p1/subjects/" + subjectId
                    + "/comments?limit=" + safeLimit + "&offset=" + safeOffset), true);
            AnimeCommentPageVO page = parseComments(root, safeOffset, safeLimit);
            write(commentCache, key, page, COMMENT_SERIALIZER);
            return page;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.warn("bangumi comments failed, subject={}, offset={}, reason={}",
                    subjectId, safeOffset, e.toString());
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, BANGUMI_UNAVAILABLE);
        }
    }

    /**
     * 取作品的 Bangumi 角色表。角色数量通常只有几十个，接口不支持分页，一次取完。
     *
     * @throws BusinessException 网络失败或返回结构不合法
     */
    public List<AnimeCharacterVO> getCharacters(long subjectId) {
        if (subjectId <= 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "缺少有效的 Bangumi 条目编号");
        }
        String key = CHARACTER_CACHE_PREFIX + subjectId;
        String cached = characterCache.get(key);
        if (cached != null) {
            try {
                JsonNode cachedRoot = JsonUtils.readTree(cached);
                return cachedRoot != null && cachedRoot.isArray()
                        ? toCharacterList(cachedRoot) : List.of();
            } catch (RuntimeException e) {
                characterCache.remove(key);
                log.warn("read bangumi character cache failed, reason={}",
                        e.getClass().getSimpleName());
            }
        }
        try {
            JsonNode root = getJson(endpointResolver.api("/v0/subjects/" + subjectId
                    + "/characters"), true);
            List<AnimeCharacterVO> characters = toCharacterList(root);
            try {
                characterCache.put(key, JsonUtils.toJson(characters));
            } catch (RuntimeException e) {
                log.warn("write bangumi character cache failed, reason={}",
                        e.getClass().getSimpleName());
            }
            return characters;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.warn("bangumi characters failed, subject={}, reason={}", subjectId, e.toString());
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, BANGUMI_UNAVAILABLE);
        }
    }

    private AnimeMetaVO loadByTitle(String title) {
        try {
            JsonNode subject = searchSubject(title);
            if (subject == null || subject.path("id").asLong() == 0) {
                return null;
            }
            long id = subject.path("id").asLong();
            AnimeMetaVO detail = loadSubject(id);
            return detail == null ? toMeta(subject) : detail;
        } catch (Exception e) {
            log.warn("bangumi metadata failed, title={}, reason={}", mask(title), e.toString());
            return null;
        }
    }

    private AnimeMetaVO loadSubject(long id) {
        try {
            JsonNode detail = getJson(endpointResolver.api("/v0/subjects/" + id), false);
            return detail == null ? null : toMeta(detail);
        } catch (Exception e) {
            log.warn("bangumi subject failed, subject={}, reason={}", id, e.toString());
            return null;
        }
    }

    private AnimeMetaVO toMeta(JsonNode item) {
        if (item == null || item.path("id").asLong() == 0) {
            return null;
        }
        JsonNode rating = item.path("rating");
        List<AnimeTagVO> tagStats = parseTagStats(item.path("tags"));
        List<String> tags = tagStats.stream().map(AnimeTagVO::getName).toList();
        String nameCn = item.path("name_cn").asText("");
        String name = item.path("name").asText("");
        return AnimeMetaVO.builder()
                .bangumiId(item.path("id").asLong())
                .name(name)
                .nameCn(nameCn)
                .summary(clean(item.path("summary").asText("")))
                .coverUrl(imageUrl(firstNonBlank(item.path("images").path("large").asText(""),
                        item.path("images").path("common").asText(""),
                        item.path("images").path("medium").asText(""))))
                .score(rating.path("score").asDouble(0))
                .rank(rating.path("rank").asInt(0))
                .votes(rating.path("total").asInt(0))
                .tags(tags)
                .tagStats(tagStats)
                .ratingCounts(parseRatingCounts(rating.path("count")))
                .airDate(item.path("date").asText(""))
                .totalEpisodes(item.path("eps").asInt(0))
                .comments(List.of())
                .build();
    }

    /**
     * 标签接口已经按人数倒序返回；截到 30 个，避免详情页无限长。
     *
     * 包内可见是为了单测能直接覆盖缺字段和计数为 0 的情况。
     */
    List<AnimeTagVO> parseTagStats(JsonNode tags) {
        if (tags == null || !tags.isArray()) {
            return List.of();
        }
        List<AnimeTagVO> stats = new ArrayList<>();
        for (JsonNode tag : tags) {
            String name = tag.path("name").asText("");
            if (name.isBlank()) {
                continue;
            }
            stats.add(new AnimeTagVO(name, Math.max(0, tag.path("count").asInt(0))));
            if (stats.size() >= MAX_TAGS) {
                break;
            }
        }
        return List.copyOf(stats);
    }

    /**
     * 评分人数固定返回 10 项，下标 0 对应 1 分，缺失补 0。
     */
    static List<Integer> parseRatingCounts(JsonNode count) {
        List<Integer> counts = new ArrayList<>(RATING_BUCKETS);
        for (int score = 1; score <= RATING_BUCKETS; score++) {
            counts.add(count == null ? 0 : Math.max(0, count.path(String.valueOf(score)).asInt(0)));
        }
        return List.copyOf(counts);
    }

    /**
     * 把 Bangumi 吐槽响应转成分页结果。
     *
     * 总数以接口的 total 为准；缺失时退回当前页条数，至少不至于把“还有更多”判错。
     */
    AnimeCommentPageVO parseComments(JsonNode root, int offset, int limit) {
        JsonNode data = root == null ? null : root.path("data");
        List<AnimeCommentVO> items = new ArrayList<>();
        if (data != null && data.isArray()) {
            for (JsonNode item : data) {
                String comment = clean(item.path("comment").asText(""));
                if (comment.isBlank()) {
                    continue;
                }
                items.add(AnimeCommentVO.builder()
                        .id(item.path("id").asLong(0))
                        .userName(item.path("user").path("nickname").asText(""))
                        .avatarUrl(imageUrl(item.path("user").path("avatar").path("small")
                                .asText("")))
                        .rate(Math.max(0, item.path("rate").asInt(0)))
                        .comment(comment)
                        .updatedAt(item.path("updatedAt").asLong(0))
                        .build());
            }
        }
        long total = root == null ? items.size()
                : Math.max(items.size(), root.path("total").asLong(items.size()));
        boolean hasMore = offset + items.size() < total;
        return AnimeCommentPageVO.builder()
                .total(total)
                .offset(offset)
                .limit(limit)
                .hasMore(hasMore)
                .items(List.copyOf(items))
                .build();
    }

    List<AnimeCharacterVO> toCharacterList(JsonNode root) {
        if (root == null || !root.isArray()) {
            return List.of();
        }
        List<AnimeCharacterVO> characters = new ArrayList<>();
        for (JsonNode item : root) {
            long id = item.path("id").asLong(0);
            String name = clean(item.path("name").asText(""));
            if (id <= 0 || name.isBlank()) {
                continue;
            }
            JsonNode actors = item.path("actors");
            String actorName = "";
            if (actors.isArray() && !actors.isEmpty()) {
                actorName = clean(actors.get(0).path("name").asText(""));
            }
            JsonNode images = item.path("images");
            // grid 是方形头像裁切；medium/large 是全身立绘，直接填方形会把头裁掉。
            characters.add(AnimeCharacterVO.builder()
                    .id(id)
                    .name(name)
                    .relation(clean(item.path("relation").asText("")))
                    .avatarUrl(imageUrl(firstNonBlank(images.path("grid").asText(""),
                            images.path("medium").asText(""),
                            images.path("small").asText(""))))
                    .actorName(actorName)
                    .build());
        }
        return List.copyOf(characters);
    }

    private JsonNode searchSubject(String title) throws IOException {
        JsonNode root = searchSubjects(title, List.of(), 1, 5);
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

    private JsonNode searchSubjects(String keyword, List<String> tags, long page, long pageSize)
            throws IOException {
        String body = JsonUtils.toJson(buildSearchBody(keyword, tags));
        long offset = (page - 1) * pageSize;
        Request request = new Request.Builder()
                .url(endpointResolver.api("/v0/search/subjects?limit=" + pageSize
                        + "&offset=" + offset))
                .header("User-Agent", USER_AGENT)
                .post(RequestBody.create(body, JSON))
                .build();
        return execute(request, false);
    }

    /**
     * 组装 Bangumi 搜索请求体。
     *
     * 标签搜索只提交 `filter.tag`，不提交 keyword：Bangumi 会把关键字当标题模糊匹配，
     * 把“萝莉”当关键字会搜到标题里带这两个字的条目，而不是打过该标签的番剧。
     */
    static Map<String, Object> buildSearchBody(String keyword, List<String> tags) {
        Map<String, Object> filter = new LinkedHashMap<>();
        filter.put("type", List.of(2));
        if (tags != null && !tags.isEmpty()) {
            filter.put("tag", tags);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        if (keyword != null && !keyword.isBlank()) {
            body.put("keyword", keyword);
        }
        body.put("filter", filter);
        return body;
    }

    /**
     * 读取 JSON。
     *
     * @param strict 为 true 时把网络失败和 HTTP 错误转成可读业务异常；
     *               元数据场景保持宽松，失败返回 null 由上层降级
     */
    private JsonNode getJson(String url, boolean strict) throws IOException {
        Request request = new Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .get()
                .build();
        return execute(request, strict);
    }

    private JsonNode execute(Request request, boolean strict) throws IOException {
        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                if (strict) {
                    throw new BusinessException(ErrorCode.SYSTEM_ERROR,
                            "Bangumi 返回了 HTTP " + response.code()
                                    + "，请稍后重试；如果填写了镜像地址，可以清空镜像后改用代理。");
                }
                return null;
            }
            return JsonUtils.readTree(ResponseLimits.readText(response.body().byteStream(),
                    BANGUMI_MAX_BYTES, response.header("Content-Type")));
        }
    }

    private <T> T read(TypedCache<String> target, String key, CacheValueSerializer<T> serializer) {
        String json = target.get(key);
        if (json == null) {
            return null;
        }
        try {
            return serializer.deserialize(json);
        } catch (RuntimeException e) {
            // 缓存内容损坏时丢弃，下一次请求会重新访问 Bangumi
            target.remove(key);
            log.warn("read bangumi cache failed, reason={}", e.getClass().getSimpleName());
            return null;
        }
    }

    private <T> void write(TypedCache<String> target, String key, T value,
                           CacheValueSerializer<T> serializer) {
        try {
            target.put(key, serializer.serialize(value));
        } catch (RuntimeException e) {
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

    /**
     * Bangumi 图床统一升级为 https，再按当前镜像配置换域名。
     * 头像和封面共用这一条路径，避免漏掉某一处仍然直连官方图床。
     */
    private String imageUrl(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String url = value.startsWith("http://")
                ? "https://" + value.substring("http://".length()) : value;
        return endpointResolver.resolveCover(url);
    }

    private String clean(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        // Bangumi 的吐槽里混有 HTML 实体和标签，先解码再清标签，避免把 &#34; 原样显示。
        return HtmlUtils.htmlUnescape(value).replace('\u00A0', ' ')
                .replaceAll("<[^>]+>", " ")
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
        private static final SearchPage EMPTY = new SearchPage(List.of(), 0);

        public static SearchPage empty() {
            return EMPTY;
        }
    }
}
