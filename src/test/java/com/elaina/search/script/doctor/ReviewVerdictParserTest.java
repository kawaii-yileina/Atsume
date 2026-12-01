package com.elaina.search.script.doctor;
import com.elaina.search.script.doctor.pipeline.FailureCause;
import com.elaina.search.script.doctor.review.ReviewVerdict;
import com.elaina.search.script.doctor.review.ReviewVerdictParser;
import com.elaina.search.script.doctor.review.ScriptReviewException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 审核结论解析测试
 *
 * @author elaina
 */
class ReviewVerdictParserTest {

    @Test
    @DisplayName("解析安全结论")
    void should_parse_safe_verdict() {
        ReviewVerdict verdict = ReviewVerdictParser.parse(
                "前置说明 {\"safe\": true, \"reasons\": []} 后置说明", "m");
        assertTrue(verdict.safe());
        assertEquals("m", verdict.model());
        assertTrue(verdict.reasons().isEmpty());
    }

    @Test
    @DisplayName("解析不安全结论与原因")
    void should_parse_unsafe_verdict() {
        ReviewVerdict verdict = ReviewVerdictParser.parse(
                "{\"safe\": false, \"reasons\": [\"硬编码 Token\"]}", "m");
        assertFalse(verdict.safe());
        assertEquals(List.of("硬编码 Token"), verdict.reasons());
    }

    @Test
    @DisplayName("输出无法解析时抛出输出不合法，而不是判定脚本不安全")
    void should_throw_on_invalid_output() {
        ScriptReviewException error = assertThrows(ScriptReviewException.class,
                () -> ReviewVerdictParser.parse("没有 JSON", "m"));
        assertEquals(FailureCause.MODEL_OUTPUT_INVALID, error.getCauseType());
    }

    @Test
    @DisplayName("字符串内带未转义换行也能解析")
    void should_tolerate_unescaped_newline() {
        ReviewVerdict verdict = ReviewVerdictParser.parse(
                "{\"safe\": true, \"reasons\": [\"第一行\n第二行\"]}", "m");
        assertTrue(verdict.safe());
    }
}
