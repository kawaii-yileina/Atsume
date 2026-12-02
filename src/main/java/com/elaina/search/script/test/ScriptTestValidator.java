package com.elaina.search.script.test;
import com.elaina.search.script.doctor.pipeline.FailureCause;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.utils.http.NetUtils;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 沙箱测试结果校验器（A4.1 §9.5 TEST 阶段 / §9.3 L4）
 * 校验项：执行成功、结构（items 数组）、必填（url/thumbUrl/title）、URL 主机在 allowedHosts、
 * 至少一个关键词有结果、**双关键词结果必须不同**（防硬编码假数据）。
 *
 * @author elaina
 */
@Component
@Slf4j
public class ScriptTestValidator {

    /**
     * 结构问题报告上限（避免刷屏）
     */
    private static final int MAX_REPORTED_PROBLEMS = 5;

    /** 搜索/详情条目里所有可能指向站点资源的字段。 */
    private static final List<String> URL_FIELDS =
            List.of("url", "thumbUrl", "detailUrl", "sourceUrl");

    /** 可直接交给播放器的媒体后缀；用于区分“播放页”和“直链”。 */
    private static final List<String> MEDIA_EXTENSIONS =
            List.of(".m3u8", ".mp4", ".webm", ".ogg", ".flv", ".mkv");

    public TestReport validate(ScriptMeta meta, TestExecution executionA, TestExecution executionB) {
        List<String> problems = new ArrayList<>();
        FailureCause failureCause = null;
        // 两个关键词独立归因，再取更严重的一侧：一个脚本失败、一个源站失败时不能判成脚本缺陷。
        if (!executionA.success()) {
            problems.add("关键词 A 执行失败: " + executionA.error());
            failureCause = ScriptRunFailureClassifier.classify(executionA);
        }
        if (!executionB.success()) {
            problems.add("关键词 B 执行失败: " + executionB.error());
            failureCause = ScriptRunFailureClassifier.combine(failureCause,
                    ScriptRunFailureClassifier.classify(executionB));
        }
        if (!problems.isEmpty()) {
            return TestReport.fail(failureCause, problems, 0, 0);
        }

        List<Map<String, Object>> itemsA = extractItems(executionA.result());
        List<Map<String, Object>> itemsB = extractItems(executionB.result());
        if (itemsA == null || itemsB == null) {
            return TestReport.fail(List.of("脚本返回结构非法：缺少 items 数组"), 0, 0);
        }
        int countA = itemsA.size();
        int countB = itemsB.size();
        if (countA == 0 && countB == 0) {
            // 执行成功但没有结果：先归为证据不足，由沙箱步骤结合关键词尝试次数决定是否重写
            return TestReport.fail(FailureCause.INCONCLUSIVE,
                    List.of("两个关键词均无结果"), 0, 0);
        }

        Set<String> allowedHosts = meta == null || meta.getAllowedHosts() == null
                ? Set.of()
                : meta.getAllowedHosts().stream().map(h -> h.toLowerCase(Locale.ROOT)).collect(java.util.stream.Collectors.toSet());

        // 每个条目至少要有一种 URL，且出现的所有 URL 都必须落在 allowedHosts；
        // 只校验第一个 URL 会漏掉详情页或 CDN 域名未声明的问题。
        for (Map<String, Object> item : concat(itemsA, itemsB)) {
            if (problems.size() >= MAX_REPORTED_PROBLEMS) {
                break;
            }
            boolean hasAnyUrl = false;
            for (String key : URL_FIELDS) {
                String value = asString(item.get(key));
                if (value == null) {
                    continue;
                }
                hasAnyUrl = true;
                if (!hostAllowed(value, allowedHosts)) {
                    problems.add("条目 " + key + " 主机不在 allowedHosts: " + value);
                }
            }
            if (!hasAnyUrl) {
                problems.add("条目缺少 url/thumbUrl/detailUrl/sourceUrl");
            }
            if (asString(item.get("title")) == null) {
                problems.add("条目缺少 title");
            }
        }

        // 反硬编码：两个不同关键词的结果集合必须不同
        Set<String> keysA = keys(itemsA);
        Set<String> keysB = keys(itemsB);
        if (!keysA.isEmpty() && keysA.equals(keysB)) {
            problems.add("关键词 A/B 返回完全相同结果，疑似硬编码假数据");
        }

        if (!problems.isEmpty()) {
            log.debug("script test validation failed, problems={}", problems);
            return TestReport.fail(problems.stream().distinct().toList(), countA, countB);
        }
        return TestReport.pass(countA, countB);
    }

    /**
     * 详情/播放测试：detail(url) 必须至少返回一个可访问的资源地址。
     *
     * 不强制要求 .m3u8/.mp4 后缀：AGE 这类站点的 units 是播放页，客户端会在点播时
     * 再调用 detail(播放页) 解析直链。这里只校验结构和 allowedHosts，避免把正常脚本误杀。
     */
    public TestReport validateDetail(ScriptMeta meta, Map<String, Object> result) {
        if (result == null) {
            return TestReport.fail(List.of("detail 返回为空"), 0, 0);
        }
        List<String> urls = new ArrayList<>();
        collectUrls(result.get("items"), urls);
        collectUrls(result.get("units"), urls);
        collectUrls(result.get("resources"), urls);
        if (urls.isEmpty()) {
            return TestReport.fail(List.of(
                    "detail 没有返回可用的地址（units/resources/items 为空或缺少 url）"), 0, 0);
        }
        Set<String> allowedHosts = meta == null || meta.getAllowedHosts() == null
                ? Set.of()
                : meta.getAllowedHosts().stream()
                        .map(host -> host.toLowerCase(Locale.ROOT))
                        .collect(java.util.stream.Collectors.toSet());
        List<String> problems = new ArrayList<>();
        for (String url : urls) {
            if (problems.size() >= MAX_REPORTED_PROBLEMS) {
                break;
            }
            if (!hostAllowed(url, allowedHosts)) {
                problems.add("detail 地址主机不在 allowedHosts: " + url);
            }
        }
        if (!problems.isEmpty()) {
            return TestReport.fail(problems.stream().distinct().toList(), urls.size(), 0);
        }
        return TestReport.pass(urls.size(), 0);
    }

    /**
     * 找出详情结果里第一条“看起来还是播放页”的地址：没有媒体后缀的 http(s) URL。
     * 播放页解析测试用它决定是否要再调用一次 detail。
     */
    public String firstPlayPageUrl(Map<String, Object> result) {
        List<String> urls = new ArrayList<>();
        collectUrls(result == null ? null : result.get("units"), urls);
        collectUrls(result == null ? null : result.get("resources"), urls);
        for (String url : urls) {
            if (!isDirectMediaUrl(url)) {
                return url;
            }
        }
        return null;
    }

    public boolean hasDirectMediaUrl(Map<String, Object> result) {
        List<String> urls = new ArrayList<>();
        collectUrls(result == null ? null : result.get("units"), urls);
        collectUrls(result == null ? null : result.get("resources"), urls);
        return urls.stream().anyMatch(this::isDirectMediaUrl);
    }

    private boolean isDirectMediaUrl(String url) {
        try {
            String path = URI.create(url).getPath();
            if (path == null) {
                return false;
            }
            String lower = path.toLowerCase(Locale.ROOT);
            return MEDIA_EXTENSIONS.stream().anyMatch(lower::endsWith);
        } catch (RuntimeException e) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private void collectUrls(Object raw, List<String> urls) {
        if (!(raw instanceof List<?> list)) {
            return;
        }
        for (Object element : list) {
            if (!(element instanceof Map<?, ?> map)) {
                continue;
            }
            Map<String, Object> item = (Map<String, Object>) map;
            String url = StringUtils.firstNonBlank(asString(item.get("url")), asString(item.get("detailUrl")));
            if (url != null) {
                urls.add(url);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> extractItems(Map<String, Object> result) {
        if (result == null) {
            return null;
        }
        Object raw = result.get("items");
        if (!(raw instanceof List<?> list)) {
            return null;
        }
        List<Map<String, Object>> items = new ArrayList<>();
        for (Object element : list) {
            if (element instanceof Map<?, ?> map) {
                items.add((Map<String, Object>) map);
            }
        }
        return items;
    }

    private Set<String> keys(List<Map<String, Object>> items) {
        Set<String> keys = new LinkedHashSet<>();
        for (Map<String, Object> item : items) {
            String url = StringUtils.firstNonBlank(asString(item.get("url")), asString(item.get("thumbUrl")));
            if (url != null) {
                keys.add(url);
            }
        }
        return keys;
    }

    private boolean hostAllowed(String url, Set<String> allowedHosts) {
        try {
            String host = URI.create(url).getHost();
            return host != null && NetUtils.hostAllowed(host, allowedHosts);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private List<Map<String, Object>> concat(List<Map<String, Object>> a, List<Map<String, Object>> b) {
        List<Map<String, Object>> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
    }

    private String asString(Object value) {
        if (value == null) {
            return null;
        }
        String s = String.valueOf(value).trim();
        return s.isEmpty() || "null".equals(s) ? null : s;
    }
}
