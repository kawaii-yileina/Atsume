package com.elaina.search.service.work;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.elaina.search.config.search.AnimeProperties;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.utils.http.BangumiEndpointResolver;
import com.elaina.search.utils.http.SafeHttpClientFactory;
import com.elaina.search.utils.text.JsonUtils;
import com.fasterxml.jackson.databind.JsonNode;

import lombok.extern.slf4j.Slf4j;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.springframework.stereotype.Service;

/**
 * Bangumi 每日放送。
 *
 * 日历接口按周一到周日分组返回当前在播的番剧，一次请求就能同时支撑
 * 放送表和本季热门，不需要逐条查详情。
 *
 * 代理复用脚本的网络配置：本机直连 Bangumi 可能被污染，必须允许走用户配置的代理。
 *
 * @author elaina
 */
@Service
@Slf4j
public class AnimeCalendarService {

    /**
     * 新版每日放送：按星期几作为键返回当天在播条目。
     *
     * 与旧版 api.bgm.tv/calendar 相比，这个接口已经去掉了名侦探柯南、海贼王这类
     * 多年连载番，条目结构里还带总集数（subject.info）和标签（subject.metaTags）。
     */
    private static final String CALENDAR_PATH = "/p1/calendar";

    private static final String USER_AGENT = "NexusSearch/1.0 (self-hosted)";

    /**
     * 总集数藏在 info 字段开头，形如「12话 / 2026年10月5日 / ...」。
     *
     * 有相当一部分条目（尤其是 WEB 短片）info 直接以日期开头，没有集数，
     * 这时宁可不显示，也不猜一个数字。
     */
    private static final Pattern EPISODE_PATTERN = Pattern.compile("^\\s*(?:全)?(\\d+)\\s*话");

    private final OkHttpClient httpClient;

    private final BangumiEndpointResolver endpointResolver;

    public AnimeCalendarService(AnimeProperties animeProperties, ScriptProperties scriptProperties,
                                BangumiEndpointResolver endpointResolver) {
        this.endpointResolver = endpointResolver;
        this.httpClient = SafeHttpClientFactory.create(animeProperties.getMetadataTimeoutMillis(),
                scriptProperties.getProxyMode(),
                scriptProperties.getProxyHost(), scriptProperties.getProxyPort(),
                scriptProperties.getProxyBypassHosts());
    }

    /**
     * 拉取七天放送表。返回顺序固定为周一到周日，缺失的星期补空列表。
     *
     * @throws IllegalStateException 网络失败或返回结构不合法
     */
    public List<CalendarDay> fetch() {
        JsonNode root;
        try (Response response = httpClient.newCall(request()).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new IllegalStateException("Bangumi 返回了 HTTP " + response.code());
            }
            root = JsonUtils.readTree(response.body().string());
        } catch (IOException e) {
            throw new IllegalStateException("请求 Bangumi 失败：" + e.getMessage(), e);
        }
        if (root == null || !root.isObject()) {
            throw new IllegalStateException("Bangumi 放送表结构不合法");
        }
        List<List<CalendarItem>> byWeekday = new ArrayList<>();
        for (int day = 0; day < 7; day++) {
            byWeekday.add(new ArrayList<>());
        }
        for (int weekday = 1; weekday <= 7; weekday++) {
            JsonNode dayNode = root.path(String.valueOf(weekday));
            if (!dayNode.isArray()) {
                continue;
            }
            for (JsonNode wrapper : dayNode) {
                // 新版把条目包在 subject 里，watchers 是当天的在追人数
                CalendarItem parsed = parseItem(wrapper.path("subject"),
                        wrapper.path("watchers").asInt(0));
                if (parsed != null) {
                    byWeekday.get(weekday - 1).add(parsed);
                }
            }
        }
        List<CalendarDay> days = new ArrayList<>(7);
        for (int day = 1; day <= 7; day++) {
            days.add(new CalendarDay(day, List.copyOf(byWeekday.get(day - 1))));
        }
        return days;
    }

    private Request request() {
        return new Request.Builder()
                .url(endpointResolver.next(CALENDAR_PATH))
                .header("User-Agent", USER_AGENT)
                .get()
                .build();
    }

    private CalendarItem parseItem(JsonNode subject, int watchers) {
        long id = subject.path("id").asLong(0);
        if (id <= 0) {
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
        return new CalendarItem(id,
                subject.path("name").asText(""),
                // 新版字段名是 nameCN（旧版是 name_cn），两个都读一遍防止上游改名
                firstNonBlank(subject.path("nameCN").asText(""),
                        subject.path("name_cn").asText("")),
                cover,
                subject.path("rating").path("score").asDouble(0),
                watchers,
                subject.path("air_date").asText(""),
                parseTotalEpisodes(subject.path("info").asText("")),
                readTags(subject.path("metaTags")));
    }

    /**
     * 从 info 开头解析总集数；拿不准时返回 0，由前端省略这一项。
     *
     * 包内可见是为了单测能直接覆盖各种 info 写法，不必为了测解析去起 HTTP。
     */
    static int parseTotalEpisodes(String info) {
        if (info == null || info.isBlank()) {
            return 0;
        }
        Matcher matcher = EPISODE_PATTERN.matcher(info);
        if (!matcher.find()) {
            return 0;
        }
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException e) {
            // 集数超出 int 的情况实际不存在，按未知处理，不影响其它字段
            return 0;
        }
    }

    private List<String> readTags(JsonNode tags) {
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

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    /**
     * 日历里的一条番剧。只保留展示和筛选需要的字段，不混用搜索用的完整元数据。
     *
     * totalEpisodes 为 0 表示接口没给出总集数；tags 是 Bangumi 原始标签，
     * 归类交给 {@link AnimeTagCategories}，避免这里和接口各维护一套切分规则。
     */
    public record CalendarItem(long bangumiId, String name, String nameCn,
                               String coverUrl, double score, int doing, String airDate,
                               int totalEpisodes, List<String> tags) {
    }

    /**
     * 一天的在播番剧。
     */
    public record CalendarDay(int weekday, List<CalendarItem> items) {
    }
}
