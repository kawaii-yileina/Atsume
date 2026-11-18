package com.elaina.search.script.quality;

import java.util.List;
import java.util.Map;

import com.elaina.search.config.script.ScriptProperties;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 规则质量评估测试（A4.1 §9.1）
 *
 * @author elaina
 */
class RuleQualityEvaluatorTest {

    private final RuleQualityEvaluator evaluator =
            new RuleQualityEvaluator(new ScriptProperties());

    private Map<String, Object> item(String title, String url, boolean withTags) {
        return withTags
                ? Map.of("title", title, "url", url, "tags", List.of("tag"))
                : Map.of("title", title, "url", url);
    }

    @Test
    @DisplayName("结果充足且字段完整 → 通过")
    void should_pass_rich_result() {
        Map<String, Object> result = Map.of("items", List.of(
                item("a", "https://e.com/a", true),
                item("b", "https://e.com/b", true),
                item("c", "https://e.com/c", true)));
        QualityReport report = evaluator.evaluate(null, result);
        assertTrue(report.passed(), report.reasons().toString());
        assertTrue(report.score() >= 60);
    }

    @Test
    @DisplayName("空结果 → 低质")
    void should_fail_empty_result() {
        QualityReport report = evaluator.evaluate(null, Map.of("items", List.of()));
        assertFalse(report.passed());
        assertTrue(report.score() == 0);
    }

    @Test
    @DisplayName("重复/缺字段/无标签 → 低质")
    void should_fail_low_quality() {
        Map<String, Object> result = Map.of("items", List.of(
                Map.of("url", "https://e.com/a"),
                Map.of("url", "https://e.com/a"),
                Map.of("url", "https://e.com/a")));
        QualityReport report = evaluator.evaluate(null, result);
        assertFalse(report.passed(), report.reasons().toString());
    }
}
