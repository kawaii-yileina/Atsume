package com.elaina.search.quality;

import com.elaina.search.quality.health.ScriptFailureClassifier;
import com.elaina.search.script.health.ScriptFailureKind;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 失败分类：网络问题不能被误判成脚本损坏，验证不能被计入失败。
 *
 * @author elaina
 */
class ScriptFailureClassifierTest {

    private final ScriptFailureClassifier classifier = new ScriptFailureClassifier();

    @Test
    @DisplayName("连接异常归为网络问题")
    void should_classify_network_cause() {
        RuntimeException error = new RuntimeException("脚本 HTTP 请求失败: https://example.com/a?token=abc",
                new java.net.ConnectException("Connection refused"));
        ScriptFailureClassifier.Classification result = classifier.classify(error);
        assertEquals(ScriptFailureKind.NETWORK, result.kind());
        assertFalse(result.verification());
        assertFalse(result.reason().contains("token=abc"));
    }

    @Test
    @DisplayName("人机验证单独标记，不计入失败")
    void should_classify_verification() {
        ScriptFailureClassifier.Classification result = classifier.classify(
                new RuntimeException("目标站点需要人工验证: https://example.com/detail/1"));
        assertEquals(ScriptFailureKind.AUTH, result.kind());
        assertTrue(result.verification());
    }

    @Test
    @DisplayName("返回结构非法归为解析失败")
    void should_classify_parse_error() {
        assertEquals(ScriptFailureKind.PARSE, classifier.classify(
                new RuntimeException("脚本 search 必须返回对象（含 items 数组）")).kind());
    }

    @Test
    @DisplayName("死循环和语句数超限归为脚本异常")
    void should_classify_script_error() {
        assertEquals(ScriptFailureKind.SCRIPT, classifier.classify(
                new RuntimeException("脚本语句数超限（疑似死循环）: x")).kind());
    }

    @Test
    @DisplayName("429 归为限流")
    void should_classify_rate_limit() {
        assertEquals(ScriptFailureKind.RATE_LIMIT, classifier.classify(
                new RuntimeException("请求过于频繁: 429")).kind());
    }

    @Test
    @DisplayName("无法识别时保留脱敏后的原始摘要")
    void should_fallback_to_unknown() {
        ScriptFailureClassifier.Classification result = classifier.classify(
                new RuntimeException("something odd happened at https://example.com/x?q=1"));
        assertEquals(ScriptFailureKind.UNKNOWN, result.kind());
        assertTrue(result.reason().contains("https://example.com"));
        assertFalse(result.reason().contains("q=1"));
    }
}
