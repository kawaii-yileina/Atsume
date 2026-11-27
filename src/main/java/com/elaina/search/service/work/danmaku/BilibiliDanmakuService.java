package com.elaina.search.service.work.danmaku;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.elaina.search.config.search.AnimeProperties;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.model.vo.danmaku.DanmakuAnimeVO;
import com.elaina.search.model.vo.danmaku.DanmakuEpisodeVO;
import com.elaina.search.model.vo.danmaku.DanmakuMatchVO;
import com.elaina.search.model.vo.animeVO.DanmakuCommentVO;
import com.elaina.search.service.work.AnimeMetadataService;
import com.elaina.search.utils.http.ResponseLimits;
import com.elaina.search.utils.http.SafeHttpClientFactory;
import com.elaina.search.utils.text.JsonUtils;
import com.fasterxml.jackson.databind.JsonNode;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.springframework.stereotype.Service;

/**
 * B 站公开弹幕读取。
 *
 * 只做读取，不涉及登录、Cookie 或发送。匹配链路是：
 * Bangumi 条目 → bangumi-data 的 B 站 season_id → 官方 season 接口的 cid
 * → comment.bilibili.com 的 XML。B 站自己的搜索接口现在需要 Wbi 签名和风控
 * Cookie，容易失效，所以不把它作为主链路。
 *
 * @author elaina
 */
@Service
@Slf4j
public class BilibiliDanmakuService {

    private static final String BILIBILI_API = "https://api.bilibili.com";
    private static final String COMMENT_API = "https://comment.bilibili.com";

    /**
     * 单集弹幕上限：热门番剧整集弹幕 XML 可能几 MB，
     * 但绝不能无上限读进 160MB 的堆里。
     */
    private static final int DANMAKU_MAX_BYTES = 10 * 1024 * 1024;
    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/124.0 Safari/537.36";
    private static final String REFERER = "https://www.bilibili.com/bangumi/";

    private final AnimeProperties properties;

    private final AnimeMetadataService metadataService;

    private final OkHttpClient httpClient;

    private final Cache<String, String> monthCache;

    private final Cache<String, BiliSeason> seasonCache;

    private final Cache<String, List<DanmakuCommentVO>> commentCache;

    private final Cache<String, String> seasonIdCache;

    public BilibiliDanmakuService(AnimeProperties properties,
                                  AnimeMetadataService metadataService,
                                  ScriptProperties scriptProperties) {
        this.properties = properties;
        this.metadataService = metadataService;
        this.httpClient = SafeHttpClientFactory.create(
                properties.getMetadataTimeoutMillis(),
                scriptProperties.getProxyMode(),
                scriptProperties.getProxyHost(),
                scriptProperties.getProxyPort(),
                scriptProperties.getProxyBypassHosts());
        this.monthCache = Caffeine.newBuilder()
                .maximumSize(48)
                .expireAfterWrite(Duration.ofSeconds(
                        properties.getBangumiDataCacheTtlSeconds()))
                .build();
        this.seasonCache = Caffeine.newBuilder()
                .maximumSize(400)
                .expireAfterWrite(Duration.ofSeconds(
                        properties.getBilibiliSeasonCacheTtlSeconds()))
                .build();
        this.commentCache = Caffeine.newBuilder()
                .maximumSize(300)
                .expireAfterWrite(Duration.ofSeconds(
                        properties.getDanmakuCacheTtlSeconds()))
                .build();
        this.seasonIdCache = Caffeine.newBuilder()
                .maximumSize(1000)
                .expireAfterWrite(Duration.ofDays(7))
                .build();
    }

    /**
     * 按番剧名搜索可用的 B 站弹幕源。
     *
     * 先用 Bangumi 搜索拿到条目和播出日期，再用 bangumi-data 映射到 B 站。
     * 结果数量限制在 8 条，避免一次搜索打出十几个外部请求。
     */
    public List<DanmakuAnimeVO> search(String keyword) {
        if (!properties.isBilibiliDanmakuEnabled() || keyword == null
                || keyword.isBlank()) {
            return List.of();
        }
        AnimeMetadataService.SearchPage page = metadataService.search(
                keyword.trim(), 1, 8);
        List<DanmakuAnimeVO> results = new ArrayList<>();
        for (var meta : page.items()) {
            if (meta.getBangumiId() == null || meta.getBangumiId() <= 0) {
                continue;
            }
            String airDate = meta.getAirDate();
            String coverUrl = meta.getCoverUrl();
            // 搜索结果可能不带 date/cover，补一次条目详情再映射月份。
            if (airDate == null || airDate.isBlank()) {
                var full = metadataService.getBySubjectId(meta.getBangumiId());
                if (full != null) {
                    airDate = full.getAirDate();
                    coverUrl = full.getCoverUrl();
                }
            }
            String seasonId = seasonIdByBangumiId(meta.getBangumiId(), airDate);
            if (seasonId == null) {
                continue;
            }
            BiliSeason season;
            try {
                season = loadSeason(seasonId);
            } catch (Exception e) {
                log.debug("skip bilibili season {}, reason={}", seasonId,
                        e.toString());
                continue;
            }
            String title = firstNonBlank(meta.getNameCn(), meta.getName(),
                    season.title());
            String subtitle = firstNonBlank(meta.getName(), season.title());
            if (subtitle.equals(title)) {
                subtitle = airDate;
            }
            results.add(DanmakuAnimeVO.builder()
                    .source("bilibili")
                    .id(seasonId)
                    .title(title)
                    .subtitle(subtitle)
                    .coverUrl(coverUrl)
                    .year(yearOf(airDate))
                    .episodeCount(season.episodes().size())
                    .build());
        }
        return results;
    }

    /**
     * 自动匹配当前番剧和集数。
     */
    public DanmakuMatchVO match(Long bangumiId, String title, String airDate,
                                int episode) {
        Long resolvedId = bangumiId;
        String resolvedDate = airDate;
        if ((resolvedId == null || resolvedId <= 0)
                && title != null && !title.isBlank()) {
            var meta = metadataService.getByTitle(title);
            if (meta != null) {
                resolvedId = meta.getBangumiId();
                resolvedDate = meta.getAirDate();
            }
        }
        if (resolvedId == null || resolvedId <= 0) {
            return noMatch("缺少 Bangumi 条目，暂时无法自动匹配 B 站弹幕。");
        }
        String seasonId = seasonIdByBangumiId(resolvedId, resolvedDate);
        if (seasonId == null) {
            return noMatch("bangumi-data 里没有找到对应的 B 站番剧，可以手动选择弹幕源。");
        }
        BiliSeason season;
        try {
            season = loadSeason(seasonId);
        } catch (Exception e) {
            log.warn("load bilibili season failed, seasonId={}, reason={}",
                    seasonId, e.toString());
            return noMatch("B 站分集加载失败，可以稍后重试或手动选择弹幕源。");
        }
        List<DanmakuEpisodeVO> episodes = season.episodes();
        int matched = episode > 0 && episode <= episodes.size()
                ? episode - 1 : -1;
        String message = matched < 0
                ? "B 站这一季只有 " + episodes.size() + " 集，没有对上当前集。"
                : "";
        return DanmakuMatchVO.builder()
                .source("bilibili")
                .anime(toAnime(season))
                .episodes(episodes)
                .matchedEpisodeIndex(matched)
                .message(message)
                .build();
    }

    /**
     * 按 season_id 直接读取分集，供手动输入 B 站链接时使用。
     */
    public DanmakuMatchVO matchBySeason(String seasonId, int episode) {
        String normalized = normalizeSeasonId(seasonId);
        if (normalized == null) {
            return noMatch("B 站番剧地址里没有识别到 ss 号。");
        }
        BiliSeason season;
        try {
            season = loadSeason(normalized);
        } catch (Exception e) {
            return noMatch("这个 B 站番剧暂时读不到分集，可能已下架或地区受限。");
        }
        int matched = episode > 0 && episode <= season.episodes().size()
                ? episode - 1 : -1;
        return DanmakuMatchVO.builder()
                .source("bilibili")
                .anime(toAnime(season))
                .episodes(season.episodes())
                .matchedEpisodeIndex(matched)
                .message(matched < 0 ? "集号超出 B 站分集范围。" : "")
                .build();
    }

    /** 读取单集弹幕，按时间升序返回。 */
    public List<DanmakuCommentVO> comments(String cid) {
        if (cid == null || !cid.matches("\\d{1,20}")) {
            return List.of();
        }
        List<DanmakuCommentVO> cached = commentCache.getIfPresent(cid);
        if (cached != null) {
            return cached;
        }
        try {
            byte[] body = getBytes(COMMENT_API + "/" + cid + ".xml");
            byte[] xml = BilibiliDanmakuParser.decompress(body);
            List<DanmakuCommentVO> comments = BilibiliDanmakuParser
                    .parseComments(xml, properties.getBilibiliCommentLimit());
            comments.sort((left, right) ->
                    Double.compare(left.getTime(), right.getTime()));
            commentCache.put(cid, comments);
            return comments;
        } catch (Exception e) {
            log.warn("bilibili danmaku failed, cid={}, reason={}", cid,
                    e.toString());
            return List.of();
        }
    }

    /** 返回 B 站弹幕源当前是否可用。 */
    public boolean enabled() {
        return properties.isBilibiliDanmakuEnabled();
    }

    private DanmakuMatchVO noMatch(String message) {
        return DanmakuMatchVO.builder()
                .source("bilibili")
                .episodes(List.of())
                .matchedEpisodeIndex(-1)
                .message(message)
                .build();
    }

    private DanmakuAnimeVO toAnime(BiliSeason season) {
        return DanmakuAnimeVO.builder()
                .source("bilibili")
                .id(season.seasonId())
                .title(season.title())
                .subtitle(season.year())
                .coverUrl(season.cover())
                .year(season.year())
                .episodeCount(season.episodes().size())
                .build();
    }

    /**
     * 用 Bangumi 条目和播出日期定位 bangumi-data 的年月分片。
     *
     * 播出日期可能和数据集归档月份差一两天，所以前后月份都试一下。
     */
    String seasonIdByBangumiId(long bangumiId, String airDate) {
        if (airDate == null || airDate.length() < 7) {
            return null;
        }
        String cacheKey = bangumiId + "|" + airDate;
        String cached = seasonIdCache.getIfPresent(cacheKey);
        if (cached != null) {
            return cached;
        }
        int year;
        int month;
        try {
            year = Integer.parseInt(airDate.substring(0, 4));
            month = Integer.parseInt(airDate.substring(5, 7));
        } catch (NumberFormatException e) {
            return null;
        }
        int[][] offsets = {{0, 0}, {0, -1}, {0, 1}, {0, -2}, {0, 2}};
        for (int[] offset : offsets) {
            int targetYear = year + offset[0];
            int targetMonth = month + offset[1];
            while (targetMonth <= 0) {
                targetMonth += 12;
                targetYear--;
            }
            while (targetMonth > 12) {
                targetMonth -= 12;
                targetYear++;
            }
            String json = loadMonth(targetYear, targetMonth);
            if (json == null) {
                continue;
            }
            String seasonId = BilibiliDanmakuParser.findBilibiliSeasonId(
                    json, bangumiId);
            if (seasonId != null) {
                seasonIdCache.put(cacheKey, seasonId);
                return seasonId;
            }
        }
        return null;
    }

    private String loadMonth(int year, int month) {
        String key = year + "-" + month;
        String cached = monthCache.getIfPresent(key);
        if (cached != null) {
            return cached;
        }
        for (String base : properties.getBangumiDataBaseUrls()) {
            if (base == null || base.isBlank()) {
                continue;
            }
            String url = base + "/" + year + "/"
                    + String.format(Locale.ROOT, "%02d", month) + ".json";
            try {
                String json = getText(url);
                if (json != null && !json.isBlank()) {
                    monthCache.put(key, json);
                    return json;
                }
            } catch (Exception e) {
                log.debug("bangumi-data month failed, url={}, reason={}", url,
                        e.toString());
            }
        }
        return null;
    }

    private BiliSeason loadSeason(String seasonId) throws IOException {
        BiliSeason cached = seasonCache.getIfPresent(seasonId);
        if (cached != null) {
            return cached;
        }
        JsonNode root = getJson(BILIBILI_API
                + "/pgc/view/web/season?season_id=" + seasonId, REFERER);
        if (root == null || root.path("code").asInt(-1) != 0) {
            throw new IOException("B 站分集接口返回错误");
        }
        JsonNode result = root.path("result");
        String title = result.path("season_title").asText("");
        String cover = result.path("cover").asText("");
        String pubTime = result.path("publish").path("pub_time").asText("");
        String year = pubTime.length() >= 4 ? pubTime.substring(0, 4) : "";
        List<DanmakuEpisodeVO> episodes = new ArrayList<>();
        for (JsonNode item : result.path("episodes")) {
            if (item.path("section_type").asInt(0) != 0) {
                continue;
            }
            String cid = item.path("cid").asText("");
            if (cid.isBlank()) {
                continue;
            }
            String longTitle = item.path("long_title").asText("");
            String number = item.path("title").asText("");
            String episodeTitle = longTitle.isBlank()
                    ? (number.isBlank() ? "第 " + (episodes.size() + 1) + " 集"
                            : "第 " + number + " 集")
                    : "第 " + number + " 集 · " + longTitle;
            episodes.add(DanmakuEpisodeVO.builder()
                    .index(episodes.size() + 1)
                    .title(episodeTitle)
                    .id(cid)
                    .durationSeconds(item.path("duration").asInt(0) / 1000)
                    .build());
        }
        BiliSeason season = new BiliSeason(seasonId, title, cover, year,
                List.copyOf(episodes));
        seasonCache.put(seasonId, season);
        return season;
    }

    private String normalizeSeasonId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.matches("\\d{1,12}")) {
            return trimmed;
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?:ss|season_id=|/ss)(\\d{1,12})",
                        java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(trimmed);
        return matcher.find() ? matcher.group(1) : null;
    }

    private JsonNode getJson(String url, String referer) throws IOException {
        byte[] body = getBytes(url, referer);
        return body.length == 0 ? null : JsonUtils.readTree(
                new String(body, StandardCharsets.UTF_8));
    }

    private String getText(String url) throws IOException {
        byte[] body = getBytes(url);
        return body.length == 0 ? null : new String(body, StandardCharsets.UTF_8);
    }

    private byte[] getBytes(String url) throws IOException {
        return getBytes(url, REFERER);
    }

    private byte[] getBytes(String url, String referer) throws IOException {
        URI uri = URI.create(url);
        Request request = new Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Referer", referer)
                .header("Accept", "*/*")
                .get()
                .build();
        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new IOException("HTTP " + response.code() + " " + uri);
            }
            return ResponseLimits.readBytes(response.body().byteStream(), DANMAKU_MAX_BYTES);
        }
    }

    private String yearOf(String airDate) {
        return airDate != null && airDate.length() >= 4
                ? airDate.substring(0, 4) : "";
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private record BiliSeason(String seasonId, String title, String cover,
                              String year,
                              List<DanmakuEpisodeVO> episodes) {
    }
}
