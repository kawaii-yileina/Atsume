package com.elaina.search.ai.runtime.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import com.elaina.search.ai.llm.LlmProvider;
import com.elaina.search.ai.llm.LlmProviderRegistry;
import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.ai.runtime.context.compaction.ContextSummarizer;
import com.elaina.search.ai.runtime.context.compaction.LlmContextSummarizer;
import com.elaina.search.ai.runtime.usage.ModelUsage;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 大模型摘要器测试：不可用或异常时返回空摘要，正常时回传真实用量，提示词按固定分段渲染。
 *
 * @author elaina
 */
class LlmContextSummarizerTest {

    @Test
    @DisplayName("角色不可用时返回空摘要，不抛异常")
    void should_return_empty_when_unavailable() {
        LlmProviderRegistry registry = mock(LlmProviderRegistry.class);
        when(registry.available(LlmRole.AGENT)).thenReturn(false);

        ContextSummarizer.Summary summary = new LlmContextSummarizer(registry, LlmRole.AGENT)
                .summarize(new ContextSummarizer.SummaryRequest("", "较早对话", 400));

        assertFalse(summary.usable());
        assertEquals(0, summary.usage().totalTokens());
    }

    @Test
    @DisplayName("摘要成功时回传模型用量")
    void should_return_usage() {
        LlmProvider provider = mock(LlmProvider.class);
        when(provider.available()).thenReturn(true);
        when(provider.completeWithUsage(anyString(), anyString()))
                .thenReturn(new LlmProvider.Completion("压缩后的背景", new ModelUsage(50, 10, 60, 0, 0)));
        LlmProviderRegistry registry = mock(LlmProviderRegistry.class);
        when(registry.available(LlmRole.AGENT)).thenReturn(true);
        when(registry.get(LlmRole.AGENT)).thenReturn(provider);

        ContextSummarizer.Summary summary = new LlmContextSummarizer(registry, LlmRole.AGENT)
                .summarize(new ContextSummarizer.SummaryRequest("", "较早对话", 400));

        assertEquals("压缩后的背景", summary.text());
        assertEquals(60, summary.usage().totalTokens());
    }

    @Test
    @DisplayName("供应商异常时返回空摘要，压缩流程继续")
    void should_return_empty_when_provider_fails() {
        LlmProvider provider = mock(LlmProvider.class);
        when(provider.available()).thenReturn(true);
        when(provider.completeWithUsage(anyString(), anyString()))
                .thenThrow(new IllegalStateException("连接中断"));
        LlmProviderRegistry registry = mock(LlmProviderRegistry.class);
        when(registry.available(LlmRole.AGENT)).thenReturn(true);
        when(registry.get(LlmRole.AGENT)).thenReturn(provider);

        ContextSummarizer.Summary summary = new LlmContextSummarizer(registry, LlmRole.AGENT)
                .summarize(new ContextSummarizer.SummaryRequest("", "较早对话", 400));

        assertFalse(summary.usable());
        assertTrue(summary.usage().isEmpty());
    }

    @Test
    @DisplayName("提示词按固定分段输出，上一份检查点单独成段并声明增量更新")
    void should_render_structured_prompt_with_previous_summary() {
        List<String> systemPrompts = new ArrayList<>();
        List<String> userPrompts = new ArrayList<>();
        LlmProvider provider = mock(LlmProvider.class);
        when(provider.available()).thenReturn(true);
        when(provider.completeWithUsage(anyString(), anyString())).thenAnswer(invocation -> {
            systemPrompts.add(invocation.getArgument(0));
            userPrompts.add(invocation.getArgument(1));
            return new LlmProvider.Completion("检查点", ModelUsage.EMPTY);
        });
        LlmProviderRegistry registry = mock(LlmProviderRegistry.class);
        when(registry.available(LlmRole.AGENT)).thenReturn(true);
        when(registry.get(LlmRole.AGENT)).thenReturn(provider);

        new LlmContextSummarizer(registry, LlmRole.AGENT).summarize(
                new ContextSummarizer.SummaryRequest("旧检查点", "新增记录", 800));

        String systemPrompt = systemPrompts.get(0);
        assertTrue(systemPrompt.contains("## 任务目标与约束"));
        assertTrue(systemPrompt.contains("## 待办"));
        assertTrue(systemPrompt.contains("逐字保留"));
        assertTrue(systemPrompt.contains("增量更新"));
        String userPrompt = userPrompts.get(0);
        assertTrue(userPrompt.contains("【上一份检查点"));
        assertTrue(userPrompt.contains("旧检查点"));
        assertTrue(userPrompt.contains("【新增对话记录】"));
        assertTrue(userPrompt.contains("800 token"));
    }
}
