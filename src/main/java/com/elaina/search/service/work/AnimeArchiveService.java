package com.elaina.search.service.work;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.elaina.search.config.discover.DiscoverLimits;
import com.elaina.search.config.script.ScriptLimits;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.utils.http.BangumiEndpointResolver;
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

/**
 * 往季番剧检索：按年份从 Bangumi 搜索接口取当年作品。
 *
 * 放送表只覆盖当季，跨季度浏览必须靠检索。搜索接口按热度排序时会同时返回
 * 评分、排名和在追人数，和放送表能拼成同一张卡片，不需要再逐条查详情。
 *
 * 接口单页最多 20 条，因此按页抓取，由上层按需增加页数；这里不缓存，
 * 缓存放在发现页服务里，方便按页失效和回退。
 *
 * 代理复用脚本的网络配置：本机直连 Bangumi 可能被 DNS 污染。
 * 镜像地址则由 {@link BangumiEndpointResolver} 统一处理。
 *
 * @author elaina
 */
@Service
@Slf4j
public class AnimeArchiveService {

    /**
     * 接口单页上限就是 20；传更大的值也只会返回 20 条。
     */
    public static final int PAGE_SIZE = 20;

    private static final String SEARCH_PATH = "/v0/search/subjects";

    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    private static final String USER_AGENT = "Atsume/1.0 (self-hosted)";

    private final OkHttpClient httpClient;

    private final BangumiEndpointResolver endpointResolver;

    public AnimeArchiveService(ScriptProperties scriptProperties,
                               BangumiEndpointResolver endpointResolver) {
        this.endpointResolver = endpointResolver;
        this.httpClient = SafeHttpClientFactory.create(DiscoverLimits.REQUEST_TIMEOUT_MILLIS,
                scriptProperties.getProxyMode(),
                scriptProperties.getProxyHost(), scriptProperties.getProxyPort(),
                ScriptLimits.PROXY_BYPASS_HOSTS);
    }

    /**
     * 取某一年的第 N 页（从 1 开始），按热度倒序。
     *
     * @throws IllegalStateException 网络失败或返回结构不合法
     */
    public List<ArchiveItem> fetchPage(int year, int pageNumber) {
        int safePage = Math.max(1, pageNumber);
        String url = endpointResolver.api(SEARCH_PATH)
                + "?limit=" + PAGE_SIZE + "&offset=" + (safePage - 1) * PAGE_SIZE;
        Request request = new Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .post(RequestBody.create(buildSearchBody(year), JSON))
                .build();
        JsonNode root;
        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new IllegalStateException("Bangumi 返回了 HTTP " + response.code());
            }
            root = JsonUtils.readTree(response.body().string());
        } catch (IOException e) {
            throw new IllegalStateException("请求 Bangumi 失败：" + e.getMessage(), e);
        }
        if (root == null || !root.isObject()) {
            throw new IllegalStateException("Bangumi 搜索结果结构不合法");
        }
        JsonNode data = root.path("data");
        if (!data.isArray()) {
            throw new IllegalStateException("Bangumi 搜索结果缺少 data");
        }
        Map<Long, ArchiveItem> items = new LinkedHashMap<>();
        for (JsonNode subject : data) {
            ArchiveItem parsed = parseItem(subject);
            if (parsed != null) {
                items.putIfAbsent(parsed.bangumiId(), parsed);
            }
        }
        return List.copyOf(items.values());
    }

    /**
     * 检索条件：只取动画，限定年份区间，按热度排序，排除 NSFW。
     *
     * 包内可见是为了单测能直接校验年份边界，不必起 HTTP。
     */
    String buildSearchBody(int year) {
        Map<String, Object> filter = new LinkedHashMap<>();
        filter.put("type", List.of(2));
        filter.put("air_date", List.of(">=" + year + "-01-01", "<" + (year + 1) + "-01-01"));
        filter.put("nsfw", false);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sort", "heat");
        body.put("filter", filter);
        return JsonUtils.toJson(body);
    }

    /**
     * 把一条搜索结果转成发现页条目；缺少 id 或名字时返回 null。
     *
     * 包内可见是为了单测能覆盖字段缺失和集数回退。
     */
    ArchiveItem parseItem(JsonNode subject) {
        if (subject == null) {
            return null;
        }
        long id = subject.path("id").asLong(0);
        String name = clean(subject.path("name").asText(""));
        String nameCn = clean(subject.path("name_cn").asText(""));
        String title = nameCn.isEmpty() ? name : nameCn;
        if (id <= 0 || title.isEmpty()) {
            return null;
        }
        JsonNode images = subject.path("images");
        String cover = firstNonBlank(images.path("large").asText(""),
                images.path("common").asText(""),
                images.path("medium").asText(""));
        // 图床地址统一升级为 https，避免本机只允许 https 出网时被重定向卡住
        if (cover.startsWith("http://")) {
            cover = "https://" + cover.substring("http://".length());
        }
        JsonNode rating = subject.path("rating");
        return new ArchiveItem(id, name, nameCn, cover,
                rating.path("score").asDouble(0),
                rating.path("total").asInt(0),
                subject.path("collection").path("doing").asInt(0),
                subject.path("date").asText(""),
                resolveEpisodes(subject),
                readTags(subject.path("meta_tags")));
    }

    /**
     * 总集数优先用 total_episodes；缺省时用 eps（已播出集数）。
     *
     * 往季作品的 eps 通常就是全集数，但正在补番的旧作可能还没播完，
     * 两种都拿不到时返回 0，由前端省略这一项。
     */
    static int resolveEpisodes(JsonNode subject) {
        int total = subject.path("total_episodes").asInt(0);
        if (total > 0) {
            return total;
        }
        return Math.max(0, subject.path("eps").asInt(0));
    }

    static List<String> readTags(JsonNode tags) {
        if (tags == null || !tags.isArray()) {
            return List.of();
        }
        List<String> values = new ArrayList<>(tags.size());
        for (JsonNode tag : tags) {
            String value = tag.asText("");
            if (!value.isBlank()) {
                values.add(value);
            }
        }
        return List.copyOf(values);
    }

    /**
     * 片名里可能带 HTML 实体或多余空白，统一收敛成单行纯文本。
     */
    static String clean(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return value.replaceAll("<[^>]+>", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&nbsp;", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    /**
     * 往季番剧的一条记录。
     *
     * doing 是当前在追人数，rated 是评分人数；两者都保留，排序时用评分，
     * 后续如果想改成“按评分人数”不用再请求接口。
     */
    public record ArchiveItem(long bangumiId, String name, String nameCn, String coverUrl,
                              double score, int rated, int doing, String airDate,
                              int totalEpisodes, List<String> tags) {
    }
}
