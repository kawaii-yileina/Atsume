package com.elaina.search.service.work;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import com.elaina.search.utils.text.JsonUtils;
import com.elaina.search.utils.http.SafeHttpClientFactory;
import com.elaina.search.config.search.AnimeProperties;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.model.vo.danmaku.DanmakuAnimeVO;
import com.elaina.search.model.vo.danmaku.DanmakuEpisodeVO;
import com.elaina.search.model.vo.danmaku.DanmakuMatchVO;
import com.elaina.search.model.vo.animeVO.DanmakuCommentVO;
import com.elaina.search.model.vo.animeVO.DanmakuResultVO;
import com.fasterxml.jackson.databind.JsonNode;

import lombok.extern.slf4j.Slf4j;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.springframework.stereotype.Service;

/**
 * DandanPlay 弹幕查询。
 *
 * 需要配置 DANDAN_APP_ID / DANDAN_APP_KEY；未配置时返回禁用状态，不影响视频播放。
 *
 * @author elaina
 */
@Service
@Slf4j
public class DanmakuService {

    private static final String API = "https://api.dandanplay.net";

    private final AnimeProperties properties;

    private final OkHttpClient httpClient;

    private final Cache<String, CacheEntry> cache;

    private final Cache<String, DandanBangumi> bangumiCache;

    public DanmakuService(AnimeProperties properties, ScriptProperties scriptProperties) {
        this.properties = properties;
        this.httpClient = SafeHttpClientFactory.create(properties.getDanmakuTimeoutMillis(),
                scriptProperties.getProxyMode(),
                scriptProperties.getProxyHost(), scriptProperties.getProxyPort(),
                scriptProperties.getProxyBypassHosts());
        this.cache = Caffeine.newBuilder()
                .maximumSize(500)
                .expireAfterWrite(Duration.ofSeconds(properties.getDanmakuCacheTtlSeconds()))
                .build();
        this.bangumiCache = Caffeine.newBuilder()
                .maximumSize(300)
                .expireAfterWrite(Duration.ofDays(1))
                .build();
    }

    /** 弹弹play 需要开放平台凭据；未配置时源不可用。 */
    public boolean enabled() {
        return properties.isDanmakuEnabled()
                && !properties.getDandanAppId().isBlank()
                && !properties.getDandanAppKey().isBlank();
    }

    /** 按标题搜索弹弹play番剧。 */
    public List<DanmakuAnimeVO> search(String keyword) {
        if (!enabled() || keyword == null || keyword.isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = getJson(API + "/api/v2/search/episodes?anime="
                    + java.net.URLEncoder.encode(keyword.trim(),
                            StandardCharsets.UTF_8) + "&v2=true");
            if (root == null) {
                return List.of();
            }
            List<DanmakuAnimeVO> results = new ArrayList<>();
            for (JsonNode anime : root.path("animes")) {
                long animeId = anime.path("animeId").asLong(0);
                if (animeId <= 0) {
                    continue;
                }
                results.add(DanmakuAnimeVO.builder()
                        .source("dandan")
                        .id(String.valueOf(animeId))
                        .title(anime.path("animeTitle").asText(""))
                        .subtitle(anime.path("typeDescription").asText(""))
                        .episodeCount(0)
                        .build());
                if (results.size() >= 10) {
                    break;
                }
            }
            return results;
        } catch (Exception e) {
            log.warn("dandan search failed, keyword={}, reason={}", keyword,
                    e.toString());
            return List.of();
        }
    }

    /** 读取弹弹play分集列表。 */
    public List<DanmakuEpisodeVO> episodes(String animeId) {
        long id = parseId(animeId);
        if (!enabled() || id <= 0) {
            return List.of();
        }
        try {
            return loadBangumi(id).episodes();
        } catch (Exception e) {
            log.warn("dandan episodes failed, animeId={}, reason={}", animeId,
                    e.toString());
            return List.of();
        }
    }

    /** 自动匹配弹弹play番剧和集数。 */
    public DanmakuMatchVO match(String title, int episode, Long bangumiId) {
        if (!enabled()) {
            return noMatch("服务端没有配置弹弹play AppId/AppKey。");
        }
        try {
            Long animeId = bangumiId == null ? null : findAnimeByBangumiId(bangumiId);
            if (animeId == null || animeId == 0) {
                animeId = findAnimeByTitle(title);
            }
            if (animeId == null || animeId == 0) {
                return noMatch("弹弹play 没有找到这部番剧。");
            }
            DandanBangumi bangumi = loadBangumi(animeId);
            int matched = episode > 0 && episode <= bangumi.episodes().size()
                    ? episode - 1 : -1;
            return DanmakuMatchVO.builder()
                    .source("dandan")
                    .anime(DanmakuAnimeVO.builder()
                            .source("dandan")
                            .id(String.valueOf(animeId))
                            .title(bangumi.title())
                            .episodeCount(bangumi.episodes().size())
                            .build())
                    .episodes(bangumi.episodes())
                    .matchedEpisodeIndex(matched)
                    .message(matched < 0 ? "弹弹play 没有对应这一集。" : "")
                    .build();
        } catch (Exception e) {
            log.warn("dandan match failed, title={}, reason={}", title,
                    e.toString());
            return noMatch("弹弹play 暂时不可用。");
        }
    }

    /** 按弹弹play episodeId 读取弹幕。 */
    public List<DanmakuCommentVO> commentsByEpisodeId(String episodeId) {
        long id = parseId(episodeId);
        if (!enabled() || id <= 0) {
            return List.of();
        }
        String key = "ep|" + id;
        CacheEntry cached = cache.getIfPresent(key);
        if (cached != null) {
            return cached.result.getComments();
        }
        try {
            JsonNode root = getJson(API + "/api/v2/comment/" + id
                    + "?withRelated=true&chConvert=1");
            if (root == null || !root.path("success").asBoolean(true)) {
                return List.of();
            }
            List<DanmakuCommentVO> comments = parseComments(root);
            cache.put(key, new CacheEntry(
                    new DanmakuResultVO(true, "", comments), 0L));
            return comments;
        } catch (Exception e) {
            log.warn("dandan danmaku failed, episodeId={}, reason={}", id,
                    e.toString());
            return List.of();
        }
    }

    private DandanBangumi loadBangumi(long animeId) throws Exception {
        DandanBangumi cached = bangumiCache.getIfPresent(String.valueOf(animeId));
        if (cached != null) {
            return cached;
        }
        JsonNode root = getJson(API + "/api/v2/bangumi/" + animeId);
        JsonNode bangumi = root == null ? null : root.path("bangumi");
        if (bangumi == null || bangumi.isMissingNode()) {
            throw new IllegalStateException("弹弹play 番剧不存在");
        }
        String animeTitle = bangumi.path("animeTitle").asText("");
        List<DanmakuEpisodeVO> episodes = new ArrayList<>();
        for (JsonNode item : bangumi.path("episodes")) {
            long episodeId = item.path("episodeId").asLong(0);
            if (episodeId <= 0) {
                continue;
            }
            int index = episodes.size() + 1;
            String episodeTitle = item.path("episodeTitle").asText("");
            episodes.add(DanmakuEpisodeVO.builder()
                    .index(index)
                    .title(episodeTitle.isBlank() ? "第 " + index + " 集"
                            : episodeTitle)
                    .id(String.valueOf(episodeId))
                    .build());
        }
        DandanBangumi result = new DandanBangumi(animeTitle,
                List.copyOf(episodes));
        bangumiCache.put(String.valueOf(animeId), result);
        return result;
    }

    private DanmakuMatchVO noMatch(String message) {
        return DanmakuMatchVO.builder()
                .source("dandan")
                .episodes(List.of())
                .matchedEpisodeIndex(-1)
                .message(message)
                .build();
    }

    private long parseId(String raw) {
        if (raw == null || !raw.matches("\\d{1,20}")) {
            return 0;
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private List<DanmakuCommentVO> parseComments(JsonNode root) {
        List<DanmakuCommentVO> comments = new ArrayList<>();
        for (JsonNode item : root.path("comments")) {
            String[] parts = item.path("p").asText("").split(",");
            if (parts.length < 4) {
                continue;
            }
            try {
                comments.add(new DanmakuCommentVO(Double.parseDouble(parts[0]),
                        Integer.parseInt(parts[1]), Integer.parseInt(parts[2]),
                        item.path("m").asText("")));
            } catch (NumberFormatException ignored) {
                // 单条弹幕格式异常时跳过
            }
        }
        return comments;
    }

    public DanmakuResultVO get(String title, int episode, Long bangumiId) {
        if (!properties.isDanmakuEnabled() || properties.getDandanAppId().isBlank()
                || properties.getDandanAppKey().isBlank()) {
            return new DanmakuResultVO(false, "未配置 DandanPlay 凭据", List.of());
        }
        String key = title + "|" + episode + "|" + (bangumiId == null ? "" : bangumiId);
        CacheEntry cached = cache.getIfPresent(key);
        if (cached != null) {
            return cached.result;
        }
        DanmakuResultVO result = load(title, episode, bangumiId);
        if (result.getMessage() == null || result.getMessage().isBlank()) {
            cache.put(key, new CacheEntry(result, 0L));
        }
        return result;
    }

    private DanmakuResultVO load(String title, int episode, Long bangumiId) {
        try {
            Long animeId = bangumiId == null ? null : findAnimeByBangumiId(bangumiId);
            if (animeId == null || animeId == 0) {
                animeId = findAnimeByTitle(title);
            }
            if (animeId == null || animeId == 0) {
                return new DanmakuResultVO(true, "未找到弹幕条目", List.of());
            }
            Long episodeId = findEpisodeId(animeId, episode);
            if (episodeId == null) {
                return new DanmakuResultVO(true, "未找到对应剧集弹幕", List.of());
            }
            JsonNode root = getJson(API + "/api/v2/comment/" + episodeId
                    + "?withRelated=true&chConvert=1");
            if (root == null) {
                return new DanmakuResultVO(true, "弹幕加载失败", List.of());
            }
            if (!root.path("success").asBoolean(true)) {
                return new DanmakuResultVO(true,
                        root.path("errorMessage").asText("弹幕服务返回错误"), List.of());
            }
            List<DanmakuCommentVO> comments = new ArrayList<>();
            for (JsonNode item : root.path("comments")) {
                String[] parts = item.path("p").asText("").split(",");
                if (parts.length < 4) {
                    continue;
                }
                try {
                    comments.add(new DanmakuCommentVO(Double.parseDouble(parts[0]),
                            Integer.parseInt(parts[1]), Integer.parseInt(parts[2]),
                            item.path("m").asText("")));
                } catch (NumberFormatException ignored) {
                    // 单条弹幕格式异常时跳过
                }
            }
            return new DanmakuResultVO(true, "", comments);
        } catch (Exception e) {
            log.warn("dandan danmaku failed, title={}, episode={}, reason={}",
                    title, episode, e.toString());
            return new DanmakuResultVO(true, "弹幕服务暂时不可用", List.of());
        }
    }

    private Long findAnimeByBangumiId(long bangumiId) throws Exception {
        JsonNode root = getJson(API + "/api/v2/bangumi/bgmtv/" + bangumiId);
        return root == null ? null : root.path("bangumi").path("animeId").asLong();
    }

    private Long findAnimeByTitle(String title) throws Exception {
        JsonNode root = getJson(API + "/api/v2/search/episodes?anime="
                + java.net.URLEncoder.encode(title, StandardCharsets.UTF_8) + "&v2=true");
        JsonNode animes = root == null ? null : root.path("animes");
        if (animes == null || !animes.isArray() || animes.isEmpty()) {
            return null;
        }
        String normalized = normalize(title);
        for (JsonNode anime : animes) {
            if (normalize(anime.path("animeTitle").asText("")).equals(normalized)) {
                return anime.path("animeId").asLong();
            }
        }
        return animes.size() == 1 ? animes.get(0).path("animeId").asLong() : null;
    }

    private String normalize(String value) {
        return value == null ? "" : value.toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}，。！？、：；（）【】《》·]+", "");
    }

    private Long findEpisodeId(long animeId, int episode) throws Exception {
        JsonNode root = getJson(API + "/api/v2/bangumi/" + animeId);
        JsonNode episodes = root == null ? null : root.path("bangumi").path("episodes");
        if (episodes == null || !episodes.isArray() || episodes.isEmpty()
                || episode < 1 || episode > episodes.size()) {
            return null;
        }
        return episodes.get(episode - 1).path("episodeId").asLong();
    }

    private JsonNode getJson(String url) throws Exception {
        URI uri = URI.create(url);
        long timestamp = Instant.now().getEpochSecond();
        String signature = sign(uri.getPath(), timestamp);
        Request request = new Request.Builder()
                .url(url)
                .header("User-Agent", "NexusSearch/1.0")
                .header("X-Auth", "1")
                .header("X-AppId", properties.getDandanAppId())
                .header("X-Timestamp", String.valueOf(timestamp))
                .header("X-Signature", signature)
                .get()
                .build();
        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                return null;
            }
            return JsonUtils.readTree(response.body().string());
        }
    }

    private String sign(String path, long timestamp) throws Exception {
        String data = properties.getDandanAppId() + timestamp + path
                + properties.getDandanAppKey();
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(data.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(digest);
    }

    private record DandanBangumi(String title,
                                 List<DanmakuEpisodeVO> episodes) {
    }

    private record CacheEntry(DanmakuResultVO result, long expiresAt) {
    }
}
