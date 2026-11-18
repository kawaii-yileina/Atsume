package com.elaina.search.script.test;
import com.elaina.search.script.model.ScriptMeta;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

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

    public TestReport validate(ScriptMeta meta, TestExecution executionA, TestExecution executionB) {
        List<String> problems = new ArrayList<>();
        if (!executionA.success()) {
            problems.add("关键词 A 执行失败: " + executionA.error());
        }
        if (!executionB.success()) {
            problems.add("关键词 B 执行失败: " + executionB.error());
        }
        if (!problems.isEmpty()) {
            return TestReport.fail(problems, 0, 0);
        }

        List<Map<String, Object>> itemsA = extractItems(executionA.result());
        List<Map<String, Object>> itemsB = extractItems(executionB.result());
        if (itemsA == null || itemsB == null) {
            return TestReport.fail(List.of("脚本返回结构非法：缺少 items 数组"), 0, 0);
        }
        int countA = itemsA.size();
        int countB = itemsB.size();
        if (countA == 0 && countB == 0) {
            return TestReport.fail(List.of("两个关键词均无结果，疑似脚本无效"), 0, 0);
        }

        Set<String> allowedHosts = meta == null || meta.getAllowedHosts() == null
                ? Set.of()
                : meta.getAllowedHosts().stream().map(h -> h.toLowerCase(Locale.ROOT)).collect(java.util.stream.Collectors.toSet());

        for (Map<String, Object> item : concat(itemsA, itemsB)) {
            if (problems.size() >= MAX_REPORTED_PROBLEMS) {
                break;
            }
            String url = firstNonBlank(asString(item.get("url")), asString(item.get("thumbUrl")));
            if (url == null) {
                problems.add("条目缺少 url/thumbUrl");
            } else if (!hostAllowed(url, allowedHosts)) {
                problems.add("条目 URL 主机不在 allowedHosts: " + url);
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
            String url = firstNonBlank(asString(item.get("url")), asString(item.get("thumbUrl")));
            if (url != null) {
                keys.add(url);
            }
        }
        return keys;
    }

    private boolean hostAllowed(String url, Set<String> allowedHosts) {
        try {
            String host = URI.create(url).getHost();
            return host != null && allowedHosts.contains(host.toLowerCase(Locale.ROOT));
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

    private String firstNonBlank(String first, String second) {
        return first != null ? first : second;
    }
}
