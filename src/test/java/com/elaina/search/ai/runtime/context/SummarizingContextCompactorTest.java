package com.elaina.search.ai.runtime.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.elaina.search.ai.runtime.context.compaction.CompactedContext;
import com.elaina.search.ai.runtime.context.compaction.CompactionRequest;
import com.elaina.search.ai.runtime.context.compaction.ContextSummarizer;
import com.elaina.search.ai.runtime.context.compaction.SummarizingContextCompactor;
import com.elaina.search.ai.runtime.usage.ModelUsage;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 摘要式上下文压缩测试：超限才压缩、旧轮次变摘要、摘要不可用时回退裁剪。
 *
 * @author elaina
 */
class SummarizingContextCompactorTest {

    private final CharRatioTokenEstimator estimator = new CharRatioTokenEstimator();

    @Test
    @DisplayName("未超过轮次和 token 上限时不调用摘要器")
    void should_not_summarize_within_limit() {
        AtomicInteger calls = new AtomicInteger();
        SummarizingContextCompactor compactor = new SummarizingContextCompactor(
                summarizing(calls, "不应出现"), estimator);
        List<ChatMessage> messages = List.of(UserMessage.from("q1"), AiMessage.from("a1"));

        CompactedContext result = compactor.compact(new CompactionRequest(messages, 100_000, 10, 2));

        assertFalse(result.changed());
        assertEquals(0, calls.get());
        assertEquals(messages, result.messages());
    }

    @Test
    @DisplayName("超过轮次上限时旧轮次压成摘要，最近轮次原样保留")
    void should_summarize_older_turns() {
        List<String> transcripts = new ArrayList<>();
        ContextSummarizer summarizer = request -> {
            transcripts.add(request.transcript());
            return new ContextSummarizer.Summary("早前确认列表页选择器为 .item",
                    new ModelUsage(100, 20, 120, 0, 0));
        };
        SummarizingContextCompactor compactor = new SummarizingContextCompactor(summarizer, estimator);

        List<ChatMessage> messages = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            messages.add(UserMessage.from("问题" + i));
            messages.add(AiMessage.from("回答" + i));
        }

        CompactedContext result = compactor.compact(new CompactionRequest(messages, 100_000, 4, 2));

        assertTrue(result.changed());
        assertEquals(120, result.usage().totalTokens());
        assertEquals(1, transcripts.size());
        assertTrue(transcripts.get(0).contains("问题1"));
        assertTrue(transcripts.get(0).contains("回答3"));
        assertFalse(transcripts.get(0).contains("问题4"));
        // 摘要 + 最近 3 轮
        assertEquals(7, result.messages().size());
        assertTrue(((UserMessage) result.messages().get(0)).singleText().contains(".item"));
        assertEquals("问题4", ((UserMessage) result.messages().get(1)).singleText());
    }

    @Test
    @DisplayName("按 token 超限也会触发摘要，而不是只在轮次超限时触发")
    void should_summarize_when_over_token_budget() {
        AtomicInteger calls = new AtomicInteger();
        SummarizingContextCompactor compactor = new SummarizingContextCompactor(
                summarizing(calls, "压缩后的背景"), estimator);

        List<ChatMessage> messages = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            messages.add(UserMessage.from("问题" + i + "x".repeat(200)));
            messages.add(AiMessage.from("回答" + i));
        }

        CompactedContext result = compactor.compact(new CompactionRequest(messages, 400, 0, 2));

        assertEquals(1, calls.get());
        assertTrue(result.changed());
        assertTrue(result.afterTokens() <= 400);
        assertEquals("压缩后的背景",
                ((UserMessage) result.messages().get(0)).singleText().substring(
                        ((UserMessage) result.messages().get(0)).singleText().indexOf('\n') + 1));
    }

    @Test
    @DisplayName("摘要不可用时回退裁剪，上下文仍然受控")
    void should_fall_back_to_trimming_when_summary_missing() {
        SummarizingContextCompactor compactor = new SummarizingContextCompactor(
                request -> ContextSummarizer.Summary.empty(), estimator);

        CompactedContext result = compactor.compact(
                new CompactionRequest(sixTurns(), 100_000, 2, 2));

        assertTrue(result.changed());
        assertTrue(result.afterTokens() < result.beforeTokens());
        assertEquals(0, result.usage().totalTokens());
        assertEquals(4, result.messages().size());
    }

    @Test
    @DisplayName("摘要器抛异常时不影响调用方，回退裁剪")
    void should_swallow_summarizer_failure() {
        SummarizingContextCompactor compactor = new SummarizingContextCompactor(
                request -> {
                    throw new IllegalStateException("摘要服务不可用");
                }, estimator);

        CompactedContext result = compactor.compact(
                new CompactionRequest(sixTurns(), 100_000, 2, 2));

        assertTrue(result.changed());
        assertEquals(4, result.messages().size());
    }

    @Test
    @DisplayName("摘要超过目标长度时被截断，不会重新把上下文撑大")
    void should_abbreviate_oversized_summary() {
        SummarizingContextCompactor compactor = new SummarizingContextCompactor(
                request -> new ContextSummarizer.Summary(
                        "摘".repeat(5000), ModelUsage.EMPTY), estimator);

        CompactedContext result = compactor.compact(
                new CompactionRequest(sixTurns(), 100_000, 2, 2));

        String summary = ((UserMessage) result.messages().get(0)).singleText();
        assertTrue(summary.length() < 4_500);
    }

    @Test
    @DisplayName("单轮内长时间调用工具时压缩中间记录，保留任务指令和最近结果")
    void should_summarize_long_single_turn() {
        AtomicInteger calls = new AtomicInteger();
        SummarizingContextCompactor compactor = new SummarizingContextCompactor(
                summarizing(calls, "已抓取列表页"), estimator);
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(UserMessage.from("请生成脚本"));
        for (int i = 1; i <= 6; i++) {
            messages.add(AiMessage.builder().toolExecutionRequests(List.of(
                    ToolExecutionRequest.builder()
                            .id("c" + i).name("fetchPage").arguments("{}").build())).build());
            messages.add(ToolExecutionResultMessage.from(
                    "c" + i, "fetchPage", "页面内容" + "x".repeat(400)));
        }

        CompactedContext result = compactor.compact(new CompactionRequest(messages, 600, 0, 2));

        assertEquals(1, calls.get());
        assertTrue(result.changed());
        assertEquals("请生成脚本", ((UserMessage) result.messages().get(0)).singleText());
        assertTrue(((UserMessage) result.messages().get(1)).singleText().contains("已抓取列表页"));
        assertTrue(result.messages().size() <= 6);
    }

    @Test
    @DisplayName("再次压缩时把上一份检查点作为增量底稿，不重复写进对话记录")
    void should_pass_previous_summary_for_incremental_update() {
        List<ContextSummarizer.SummaryRequest> requests = new ArrayList<>();
        AtomicInteger index = new AtomicInteger();
        ContextSummarizer summarizer = request -> {
            requests.add(request);
            return new ContextSummarizer.Summary("检查点" + index.incrementAndGet(),
                    ModelUsage.EMPTY);
        };
        SummarizingContextCompactor compactor = new SummarizingContextCompactor(summarizer, estimator);

        CompactedContext first = compactor.compact(new CompactionRequest(sixTurns(), 100_000, 4, 2));
        List<ChatMessage> next = new ArrayList<>(first.messages());
        for (int i = 7; i <= 11; i++) {
            next.add(UserMessage.from("问题" + i));
            next.add(AiMessage.from("回答" + i));
        }

        compactor.compact(new CompactionRequest(next, 100_000, 4, 2));

        assertEquals(2, requests.size());
        assertTrue(requests.get(1).previousSummary().contains("检查点1"));
        assertFalse(requests.get(1).transcript().contains("检查点1"));
    }

    @Test
    @DisplayName("链接和状态码即使摘要没写，也会随检查点自动保留")
    void should_keep_key_evidence_in_summary() {
        SummarizingContextCompactor compactor = new SummarizingContextCompactor(
                request -> new ContextSummarizer.Summary("没有任何链接", ModelUsage.EMPTY), estimator);
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(UserMessage.from("抓取 https://example.com/list?q=test 失败，HTTP 403。"));
        messages.add(AiMessage.from("已记录"));
        for (int i = 1; i <= 5; i++) {
            messages.add(UserMessage.from("问题" + i));
            messages.add(AiMessage.from("回答" + i));
        }

        CompactedContext result = compactor.compact(new CompactionRequest(messages, 100_000, 4, 2));

        String summary = ((UserMessage) result.messages().get(0)).singleText();
        assertTrue(summary.contains("https://example.com/list?q=test"));
        assertTrue(summary.contains("HTTP 403"));
    }

    private ContextSummarizer summarizing(AtomicInteger calls, String text) {
        return request -> {
            calls.incrementAndGet();
            return new ContextSummarizer.Summary(text, ModelUsage.EMPTY);
        };
    }

    private List<ChatMessage> sixTurns() {
        List<ChatMessage> messages = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            messages.add(UserMessage.from("问题" + i));
            messages.add(AiMessage.from("回答" + i));
        }
        return messages;
    }
}
