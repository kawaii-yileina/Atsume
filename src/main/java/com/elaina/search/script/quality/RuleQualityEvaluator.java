package com.elaina.search.script.quality;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.script.model.ScriptMeta;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 确定性规则质量评估（A4.1 §9.1）
 * 从条目数量、必填字段、重复度、标签丰富度等可判定维度打分，低于阈值判定低质触发修订。
 * 语义相关性由可选的 LLM 评估器补充。
 *
 * @author elaina
 */
@Component
@RequiredArgsConstructor
public class RuleQualityEvaluator implements QualityEvaluator {

    private final ScriptProperties properties;

    @Override
    public QualityReport evaluate(ScriptMeta meta, Map<String, Object> result) {
        List<Map<String, Object>> items = extractItems(result);
        if (items.isEmpty()) {
            return new QualityReport(false, 0, List.of("无结果条目"));
        }
        int score = 100;
        List<String> reasons = new ArrayList<>();

        if (items.size() < 3) {
            score -= 20;
            reasons.add("结果偏少（" + items.size() + " 条）");
        }

        Set<String> urls = new HashSet<>();
        int missingUrl = 0;
        int missingTitle = 0;
        int tagged = 0;
        int duplicated = 0;
        for (Map<String, Object> item : items) {
            String url = asString(item.get("url"));
            if (url == null) {
                missingUrl++;
            } else if (!urls.add(url)) {
                duplicated++;
            }
            if (asString(item.get("title")) == null) {
                missingTitle++;
            }
            Object tags = item.get("tags");
            if (tags instanceof List<?> list && !list.isEmpty()) {
                tagged++;
            }
        }
        if (missingUrl > 0) {
            score -= Math.min(missingUrl * 15, 30);
            reasons.add(missingUrl + " 条缺少 url");
        }
        if (missingTitle > 0) {
            score -= Math.min(missingTitle * 10, 30);
            reasons.add(missingTitle + " 条缺少标题");
        }
        if (duplicated > 0) {
            score -= Math.min(duplicated * 10, 30);
            reasons.add(duplicated + " 条重复");
        }
        if (tagged == 0) {
            score -= 10;
            reasons.add("条目普遍缺少标签（相关性信号弱）");
        }

        score = Math.max(score, 0);
        boolean passed = score >= properties.getDevQualityMinScore();
        if (passed && reasons.isEmpty()) {
            reasons.add("质量校验通过");
        }
        return new QualityReport(passed, score, List.copyOf(reasons));
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> extractItems(Map<String, Object> result) {
        if (result == null) {
            return List.of();
        }
        Object raw = result.get("items");
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> items = new ArrayList<>();
        for (Object element : list) {
            if (element instanceof Map<?, ?> map) {
                items.add((Map<String, Object>) map);
            }
        }
        return items;
    }

    private String asString(Object value) {
        if (value == null) {
            return null;
        }
        String s = String.valueOf(value).trim();
        return s.isEmpty() || "null".equals(s) ? null : s;
    }
}
