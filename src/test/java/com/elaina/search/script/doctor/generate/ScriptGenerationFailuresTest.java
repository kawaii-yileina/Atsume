package com.elaina.search.script.doctor.generate;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 生成失败原因翻译测试。
 *
 * @author elaina
 */
class ScriptGenerationFailuresTest {

    @Test
    @DisplayName("其他模型错误保留原始消息")
    void should_keep_original_message() {
        String message = ScriptGenerationFailures.describe(new RuntimeException("connection reset"));

        assertTrue(message.contains("模型调用失败"));
        assertTrue(message.contains("connection reset"));
    }

    @Test
    @DisplayName("没有错误消息时给出明确兜底")
    void should_fallback_when_message_blank() {
        String message = ScriptGenerationFailures.describe(new RuntimeException());

        assertTrue(message.contains("未知错误"));
    }
}
