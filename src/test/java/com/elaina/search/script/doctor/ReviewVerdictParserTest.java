package com.elaina.search.script.doctor;
import com.elaina.search.script.doctor.review.ReviewVerdict;
import com.elaina.search.script.doctor.review.ReviewVerdictParser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
    @DisplayName("输出无法解析时按不安全处理")
    void should_fail_closed_on_invalid_output() {
        ReviewVerdict verdict = ReviewVerdictParser.parse("没有 JSON", "m");
        assertFalse(verdict.safe());
        assertTrue(verdict.reasons().get(0).contains("无法解析"));
    }
}
