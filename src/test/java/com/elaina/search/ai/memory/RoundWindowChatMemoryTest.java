package com.elaina.search.ai.memory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import com.elaina.search.ai.runtime.context.CharRatioTokenEstimator;
import com.elaina.search.ai.runtime.context.compaction.ContextSummarizer;
import com.elaina.search.ai.runtime.context.compaction.SummarizingContextCompactor;
import com.elaina.search.ai.runtime.usage.ModelUsage;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 按轮次裁剪的会话记忆测试（P0-3）：保留最近整轮、绝不拆散工具调用/结果配对
 *
 * @author elaina
 */
class RoundWindowChatMemoryTest {

    private static final class InMemoryStore implements ChatMemoryStore {

        private final Map<Object, List<ChatMessage>> map = new HashMap<>();

        @Override
        public List<ChatMessage> getMessages(Object memoryId) {
            return new ArrayList<>(map.getOrDefault(memoryId, List.of()));
        }

        @Override
        public void updateMessages(Object memoryId, List<ChatMessage> messages) {
            map.put(memoryId, new ArrayList<>(messages));
        }

        @Override
        public void deleteMessages(Object memoryId) {
            map.remove(memoryId);
        }
    }

    @Test
    @DisplayName("只保留最近 N 轮，且轮内消息完整")
    void should_keep_last_turns() {
        RoundWindowChatMemory memory = new RoundWindowChatMemory("s1", new InMemoryStore(), 2, 1_000_000);
        memory.add(UserMessage.from("u1"));
        memory.add(AiMessage.from("a1"));
        memory.add(UserMessage.from("u2"));
        memory.add(AiMessage.from("a2"));
        memory.add(UserMessage.from("u3"));
        memory.add(AiMessage.from("a3"));

        List<ChatMessage> messages = memory.messages();
        assertEquals(4, messages.size());
        assertEquals("u2", ((UserMessage) messages.get(0)).singleText());
        assertEquals("a2", ((AiMessage) messages.get(1)).text());
        assertEquals("u3", ((UserMessage) messages.get(2)).singleText());
        assertEquals("a3", ((AiMessage) messages.get(3)).text());
    }

    @Test
    @DisplayName("工具调用/结果与所属轮次一起保留，不被拆散")
    void should_keep_tool_pairs_intact() {
        RoundWindowChatMemory memory = new RoundWindowChatMemory("s2", new InMemoryStore(), 1, 1_000_000);
        memory.add(UserMessage.from("u1"));
        memory.add(AiMessage.builder().toolExecutionRequests(List.of(
                ToolExecutionRequest.builder().id("c1").name("search").arguments("{}").build())).build());
        memory.add(ToolExecutionResultMessage.from("c1", "search", "结果"));
        memory.add(UserMessage.from("u2"));
        memory.add(AiMessage.from("a2"));

        List<ChatMessage> messages = memory.messages();
        assertEquals(2, messages.size());
        assertEquals("u2", ((UserMessage) messages.get(0)).singleText());
        assertEquals("a2", ((AiMessage) messages.get(1)).text());
    }

    @Test
    @DisplayName("近似 token 预算：超出时继续丢弃最旧整轮")
    void should_trim_by_token_budget() {
        // 每轮约 1000 字符 -> 约 500 token；预算 900 只能留 1 轮
        RoundWindowChatMemory memory = new RoundWindowChatMemory("s3", new InMemoryStore(), 10, 900);
        memory.add(UserMessage.from("x".repeat(1000)));
        memory.add(AiMessage.from("y".repeat(1000)));
        memory.add(UserMessage.from("latest"));
        memory.add(AiMessage.from("answer"));

        List<ChatMessage> messages = memory.messages();
        assertEquals(2, messages.size());
        assertEquals("latest", ((UserMessage) messages.get(0)).singleText());
    }

    @Test
    @DisplayName("摘要压缩结果写回记忆，重复读取不会重复调用摘要模型")
    void should_persist_summary_and_not_resummarize() {
        AtomicInteger calls = new AtomicInteger();
        ContextSummarizer summarizer = request -> {
            calls.incrementAndGet();
            return new ContextSummarizer.Summary("早前确认过列表页", ModelUsage.EMPTY);
        };
        RoundWindowChatMemory memory = new RoundWindowChatMemory("s4", new InMemoryStore(), 2, 1_000_000,
                new SummarizingContextCompactor(summarizer, new CharRatioTokenEstimator()));

        memory.add(UserMessage.from("u1"));
        memory.add(AiMessage.from("a1"));
        memory.add(UserMessage.from("u2"));
        memory.add(AiMessage.from("a2"));
        assertEquals(0, calls.get());
        memory.add(UserMessage.from("u3"));

        List<ChatMessage> firstRead = memory.messages();
        List<ChatMessage> secondRead = memory.messages();

        assertEquals(1, calls.get());
        assertEquals(2, firstRead.size());
        assertTrue(((UserMessage) firstRead.get(0)).singleText().contains("早前确认过列表页"));
        assertEquals("u3", ((UserMessage) firstRead.get(1)).singleText());
        assertEquals(1, calls.get());
        assertEquals(2, secondRead.size());
    }
}
