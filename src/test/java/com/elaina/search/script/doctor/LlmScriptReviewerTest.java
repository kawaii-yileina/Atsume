package com.elaina.search.script.doctor;
import com.elaina.search.script.doctor.pipeline.FailureCause;
import com.elaina.search.script.doctor.review.LlmScriptReviewer;
import com.elaina.search.script.doctor.review.ReviewVerdict;
import com.elaina.search.script.doctor.review.ScriptReviewException;

import com.elaina.search.ai.llm.LlmProvider;
import com.elaina.search.ai.llm.LlmProviderRegistry;
import com.elaina.search.ai.llm.LlmRole;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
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
    @DisplayName("输出无法解析：按输出不合法抛出，不判定脚本不安全")
    void should_throw_output_invalid() {
        givenModelOutput("模型胡说八道，没有 JSON");
        ScriptReviewException error = assertThrows(ScriptReviewException.class,
                () -> reviewer.review("script"));
        assertEquals(FailureCause.MODEL_OUTPUT_INVALID, error.getCauseType());
    }

    @Test
    @DisplayName("模型调用失败：归为模型服务不可用")
    void should_classify_model_call_failure() {
        LlmProvider provider = mock(LlmProvider.class);
        when(provider.available()).thenReturn(true);
        when(provider.modelName()).thenReturn("fake-reviewer");
        when(provider.completeWithUsage(anyString(), anyString()))
                .thenThrow(new RuntimeException("402 Insufficient account balance"));
        when(registry.get(LlmRole.REVIEWER)).thenReturn(provider);

        ScriptReviewException error = assertThrows(ScriptReviewException.class,
                () -> reviewer.review("script"));
        assertEquals(FailureCause.MODEL_UNAVAILABLE, error.getCauseType());
    }

    @Test
    @DisplayName("审核用量计入任务预算")
    void should_consume_review_usage_into_budget() {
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
                return "{\"safe\": true, \"reasons\": []}";
            }

            @Override
            public com.elaina.search.ai.llm.LlmProvider.Completion completeWithUsage(
                    String systemPrompt, String userPrompt) {
                return new com.elaina.search.ai.llm.LlmProvider.Completion(
                        "{\"safe\": true, \"reasons\": []}",
                        new com.elaina.search.ai.runtime.usage.ModelUsage(37, 5, 42, 0, 0));
            }
        };
        when(registry.get(LlmRole.REVIEWER)).thenReturn(provider);
        com.elaina.search.ai.runtime.usage.TaskTokenBudget budget =
                new com.elaina.search.ai.runtime.usage.TaskTokenBudget(1_000);

        reviewer.review("script", false, budget);

        assertEquals(42, budget.usedTokens());
    }
}
