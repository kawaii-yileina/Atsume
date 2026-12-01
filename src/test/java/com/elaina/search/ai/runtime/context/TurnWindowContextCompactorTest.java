package com.elaina.search.ai.runtime.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import com.elaina.search.ai.runtime.context.compaction.CompactedContext;
import com.elaina.search.ai.runtime.context.compaction.CompactionRequest;
import com.elaina.search.ai.runtime.context.compaction.TurnWindowContextCompactor;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TurnWindowContextCompactorTest {

    private final TurnWindowContextCompactor compactor =
            new TurnWindowContextCompactor(new CharRatioTokenEstimator());

    @Test
    @DisplayName("预算充足时只按轮数保留最近整轮，系统消息始终保留")
    void should_keep_recent_turns_and_system_message() {
        List<ChatMessage> messages = List.of(
                SystemMessage.from("system"),
                UserMessage.from("u1"),
                AiMessage.from("a1"),
                UserMessage.from("u2"),
                AiMessage.from("a2"));

        CompactedContext result = compactor.compact(new CompactionRequest(messages, 100_000, 1, 2));

        assertEquals(3, result.messages().size());
        assertEquals("system", ((SystemMessage) result.messages().get(0)).text());
        assertEquals("u2", ((UserMessage) result.messages().get(1)).singleText());
        assertEquals("a2", ((AiMessage) result.messages().get(2)).text());
    }

    @Test
    @DisplayName("超预算时先丢最旧轮次，最近一轮必须保留")
    void should_drop_oldest_turn_when_over_budget() {
        List<ChatMessage> messages = List.of(
                UserMessage.from("x".repeat(4_000)),
                AiMessage.from("y".repeat(4_000)),
                UserMessage.from("latest"),
                AiMessage.from("answer"));

        CompactedContext result = compactor.compact(new CompactionRequest(messages, 100, 10, 2));

        assertEquals(2, result.messages().size());
        assertEquals("latest", ((UserMessage) result.messages().get(0)).singleText());
        assertTrue(result.beforeTokens() > result.afterTokens());
    }

    @Test
    @DisplayName("单轮超预算时压缩较早工具结果，保留工具调用与结果配对")
    void should_prune_old_tool_results_inside_single_turn() {
        String huge = "z".repeat(4_000);
        List<ChatMessage> messages = List.of(
                UserMessage.from("search"),
                AiMessage.from("call"),
                ToolExecutionResultMessage.from("t1", "fetchPage", huge),
                ToolExecutionResultMessage.from("t2", "fetchJson", huge),
                AiMessage.from("answer"));

        CompactedContext result = compactor.compact(new CompactionRequest(messages, 500, 10, 1));

        assertEquals(5, result.messages().size(), "不能用丢消息的方式拆散工具配对");
        ToolExecutionResultMessage first = (ToolExecutionResultMessage) result.messages().get(2);
        assertTrue(first.text().length() < huge.length());
        assertTrue(first.text().contains("已压缩"));
        assertTrue(result.afterTokens() <= result.beforeTokens());
    }

    @Test
    @DisplayName("未超预算时不修改消息")
    void should_not_change_when_within_budget() {
        List<ChatMessage> messages = List.of(UserMessage.from("hello"), AiMessage.from("hi"));

        CompactedContext result = compactor.compact(new CompactionRequest(messages, 100_000, 10, 2));

        assertFalse(result.changed());
        assertEquals(messages, result.messages());
    }
}
