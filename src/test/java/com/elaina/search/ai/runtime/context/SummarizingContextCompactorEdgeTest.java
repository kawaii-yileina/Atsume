package com.elaina.search.ai.runtime.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.elaina.search.ai.runtime.context.compaction.CompactedContext;
import com.elaina.search.ai.runtime.context.compaction.CompactionRequest;
import com.elaina.search.ai.runtime.context.compaction.SummarizingContextCompactor;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 摘要压缩的边界场景：超预算来自最近消息时不能反复调用摘要模型，也不能切出空尾段。
 *
 * @author elaina
 */
class SummarizingContextCompactorEdgeTest {

    private final CharRatioTokenEstimator estimator = new CharRatioTokenEstimator();

    @Test
    @DisplayName("单轮只有两条消息且超预算时不抛异常，也不调用摘要器")
    void should_fall_back_without_summarizing_short_turn() {
        AtomicInteger calls = new AtomicInteger();
        SummarizingContextCompactor compactor = new SummarizingContextCompactor(
                request -> {
                    calls.incrementAndGet();
                    return new com.elaina.search.ai.runtime.context.compaction
                            .ContextSummarizer.Summary("不应出现",
                            com.elaina.search.ai.runtime.usage.ModelUsage.EMPTY);
                }, estimator);
        List<ChatMessage> messages = List.of(
                UserMessage.from("长文内容".repeat(500)),
                AiMessage.from("回答"));

        CompactedContext result = compactor.compact(new CompactionRequest(messages, 100, 0, 2));

        assertEquals(0, calls.get());
        assertFalse(result.messages().isEmpty());
    }

    @Test
    @DisplayName("超预算集中在最近消息时不调用摘要器，避免每次读取都重复调用模型")
    void should_skip_summary_when_recent_messages_dominate() {
        AtomicInteger calls = new AtomicInteger();
        SummarizingContextCompactor compactor = new SummarizingContextCompactor(
                request -> {
                    calls.incrementAndGet();
                    return new com.elaina.search.ai.runtime.context.compaction
                            .ContextSummarizer.Summary("摘要",
                            com.elaina.search.ai.runtime.usage.ModelUsage.EMPTY);
                }, estimator);
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(UserMessage.from("问题1"));
        messages.add(AiMessage.from("回答1"));
        messages.add(UserMessage.from("问题2"));
        messages.add(AiMessage.from("回答2"));
        messages.add(UserMessage.from("长文内容".repeat(500)));

        CompactedContext result = compactor.compact(new CompactionRequest(messages, 200, 3, 2));

        assertEquals(0, calls.get());
        assertTrue(result.changed());
    }
}
