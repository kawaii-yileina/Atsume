package com.elaina.search.script.doctor;
import com.elaina.search.script.doctor.review.LlmScriptReviewer;
import com.elaina.search.script.doctor.review.ReviewVerdict;

import java.util.List;

import com.elaina.search.ai.llm.LlmProvider;
import com.elaina.search.ai.llm.LlmProviderRegistry;
import com.elaina.search.ai.llm.LlmRole;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * LLM 安全审核测试：结构化解析 + 解析失败保守判定（不调用真实模型）
 *
 * @author elaina
 */
class LlmScriptReviewerTest {

    private LlmProviderRegistry registry;

    private LlmScriptReviewer reviewer;

    @BeforeEach
    void setUp() {
        registry = mock(LlmProviderRegistry.class);
        when(registry.available(LlmRole.REVIEWER)).thenReturn(true);
        reviewer = new LlmScriptReviewer(registry);
    }

    private void givenModelOutput(String output) {
        LlmProvider provider = new LlmProvider() {
            @Override
            public String modelName() {
                return "fake-reviewer";
            }

            @Override
            public boolean available() {
                return true;
            }

            @Override
            public String complete(String systemPrompt, String userPrompt) {
                return output;
            }
        };
        when(registry.get(LlmRole.REVIEWER)).thenReturn(provider);
    }

    @Test
    @DisplayName("安全判定：解析 safe=true")
    void should_parse_safe_verdict() {
        givenModelOutput("{\"safe\": true, \"reasons\": []}");
        ReviewVerdict verdict = reviewer.review("script");
        assertTrue(verdict.safe());
        assertFalse(verdict.reasons().contains("无法解析"));
    }

    @Test
    @DisplayName("不安全判定：带原因（含前后文也能抽取 JSON）")
    void should_parse_unsafe_verdict() {
        givenModelOutput("结论如下：{\"safe\": false, \"reasons\": [\"硬编码凭据\"]} 请修订。");
        ReviewVerdict verdict = reviewer.review("script");
        assertFalse(verdict.safe());
        assertTrue(verdict.reasons().contains("硬编码凭据"));
    }

    @Test
    @DisplayName("解析失败：保守判定为不安全")
    void should_fail_closed_on_unparseable() {
        givenModelOutput("模型胡说八道，没有 JSON");
        ReviewVerdict verdict = reviewer.review("script");
        assertFalse(verdict.safe());
        assertTrue(verdict.reasons().stream().anyMatch(reason -> reason.contains("无法解析")));
    }
}
