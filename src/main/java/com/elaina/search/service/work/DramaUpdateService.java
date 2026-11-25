package com.elaina.search.service.work;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.elaina.search.config.discover.DiscoverProperties;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.utils.http.SafeHttpClientFactory;
import com.elaina.search.utils.text.JsonUtils;
import com.fasterxml.jackson.databind.JsonNode;

import lombok.extern.slf4j.Slf4j;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Service;

/**
 * 影视最近更新：从非凡资源读取最近上架的电影和连续剧。
 *
 * 这个接口是全站内容流，动漫和综艺占了一半以上，所以不能直接取第一页。
 * 父分类字段 {@code type_id_1} 能稳定区分电影（1）和连续剧（2），
 * 服务端按它过滤，既不用维护类型名映射，也不会把动漫当成影视。
 *
 * 代理沿用脚本的网络配置：本机直连该站会被 DNS 污染或连接重置。
 *
 * @author elaina
 */
@Service
@Slf4j
public class DramaUpdateService {

    /**
     * 电影父分类。接口里 1 是电影片，2 是连续剧，3 是综艺，4 是动漫。
     */
    private static final int MOVIE_PARENT_ID = 1;

    private static final int SERIES_PARENT_ID = 2;

    /**
     * 接口单页上限就是 100，传更大的值也只会返回 100 条。
     */
    private static final int PAGE_SIZE = 100;

    private static final String USER_AGENT = "NexusSearch/1.0 (self-hosted)";

    private final OkHttpClient httpClient;

    private final DiscoverProperties properties;

    public DramaUpdateService(DiscoverProperties properties, ScriptProperties scriptProperties) {
        this.properties = properties;
        this.httpClient = SafeHttpClientFactory.create(properties.getRequestTimeoutMillis(),
                scriptProperties.getProxyMode(),
                scriptProperties.getProxyHost(), scriptProperties.getProxyPort(),
                scriptProperties.getProxyBypassHosts());
    }

    /**
     * 拉取最近上架的电影和连续剧，按更新时间倒序。
     *
     * 第一页失败直接抛错，让发现页显示可读原因；后续页失败只记录日志并保留已拿到的数据，
     * 因为“少几条”比“整块空白”更有用。
     */
    public List<DramaItem> fetch() {
        String baseUrl = normalizeBaseUrl(properties.getDramaApiUrl());
        int pages = Math.max(1, properties.getDramaFetchPages());
        Map<Long, DramaItem> items = new LinkedHashMap<>();
        for (int page = 1; page <= pages; page++) {
            List<DramaItem> pageItems;
            try {
                pageItems = fetchPage(baseUrl, page);
            } catch (RuntimeException e) {
                if (page == 1) {
                    throw e;
                }
                log.warn("drama page skipped, page={}, reason={}", page, e.getMessage());
                break;
            }
            for (DramaItem item : pageItems) {
                items.putIfAbsent(item.vodId(), item);
            }
        }
        List<DramaItem> result = new ArrayList<>(items.values());
        result.sort(Comparator.comparing(DramaItem::updatedAt, Comparator.reverseOrder()));
        return List.copyOf(result);
    }

    private List<DramaItem> fetchPage(String baseUrl, int page) {
        HttpUrl url = HttpUrl.get(baseUrl + "?ac=detail&pg=" + page + "&pagesize=" + PAGE_SIZE);
        Request request = new Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .get()
                .build();
        JsonNode root;
        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new IllegalStateException("非凡资源返回了 HTTP " + response.code());
            }
            root = JsonUtils.readTree(response.body().string());
        } catch (IOException e) {
            throw new IllegalStateException("请求非凡资源失败：" + e.getMessage(), e);
        }
        if (root == null) {
            throw new IllegalStateException("非凡资源返回了空数据");
        }
        JsonNode list = root.path("list");
        if (!list.isArray()) {
            throw new IllegalStateException("非凡资源返回格式异常");
        }
        List<DramaItem> items = new ArrayList<>(list.size());
        for (JsonNode row : list) {
            DramaItem parsed = parseItem(row);
            if (parsed != null) {
                items.add(parsed);
            }
        }
        return items;
    }

    /**
     * 把一条接口记录转成发现页条目；父分类不是电影或连续剧时返回 null。
     *
     * 包内可见是为了单测能直接覆盖字段缺失、动漫过滤和分类判断，不必起 HTTP。
     */
    static DramaItem parseItem(JsonNode row) {
        if (row == null) {
            return null;
        }
        long vodId = row.path("vod_id").asLong(0);
        String title = clean(row.path("vod_name").asText(""));
        if (vodId <= 0 || title.isEmpty()) {
            return null;
        }
        int parentId = row.path("type_id_1").asInt(0);
        String category = switch (parentId) {
            case MOVIE_PARENT_ID -> "movie";
            case SERIES_PARENT_ID -> "series";
            default -> "";
        };
        if (category.isEmpty()) {
            return null;
        }
        String typeName = clean(row.path("type_name").asText(""));
        String area = clean(row.path("vod_area").asText(""));
        String year = clean(row.path("vod_year").asText(""));
        String remarks = clean(row.path("vod_remarks").asText(""));
        String updatedAt = clean(row.path("vod_time").asText(""));
        if (updatedAt.isEmpty()) {
            updatedAt = clean(row.path("vod_pubdate").asText(""));
        }
        return new DramaItem(vodId, title, clean(row.path("vod_sub").asText("")),
                clean(row.path("vod_pic").asText("")), category, typeName,
                remarks, year, area, updatedAt);
    }

    /**
     * 片名和备注里可能带 HTML 实体或标签，统一转成纯文本，避免卡片上出现 &amp; 之类的字符。
     */
    static String clean(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return Jsoup.parse(value).text().replaceAll("\\s+", " ").trim();
    }

    private String normalizeBaseUrl(String url) {
        String value = url == null ? "" : url.trim();
        if (value.isEmpty()) {
            return "https://cj.ffzyapi.com/api.php/provide/vod/";
        }
        while (value.endsWith("?")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    /**
     * 影视最近更新的一条记录。
     *
     * category 只会是 movie 或 series；remarks 是接口给的更新进度或清晰度说明，
     * 为空时前端只显示类型和年份。
     */
    public record DramaItem(long vodId, String title, String originalTitle, String coverUrl,
                            String category, String typeName, String remarks, String year,
                            String area, String updatedAt) {
    }
}
