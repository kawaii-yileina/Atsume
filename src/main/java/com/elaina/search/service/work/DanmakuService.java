package com.elaina.search.service.work;
import com.elaina.search.model.entity.user.User;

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

    public DanmakuService(AnimeProperties properties, ScriptProperties scriptProperties) {
        this.properties = properties;
        this.httpClient = SafeHttpClientFactory.create(properties.getDanmakuTimeoutMillis(),
                scriptProperties.getProxyHost(), scriptProperties.getProxyPort(),
                scriptProperties.getProxyBypassHosts());
        this.cache = Caffeine.newBuilder()
                .maximumSize(500)
                .expireAfterWrite(Duration.ofSeconds(properties.getDanmakuCacheTtlSeconds()))
                .build();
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

    private record CacheEntry(DanmakuResultVO result, long expiresAt) {
    }
}
