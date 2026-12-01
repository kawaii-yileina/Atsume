package com.elaina.search.ai.runtime.loop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import com.elaina.search.ai.runtime.context.ToolResult;
import com.elaina.search.ai.runtime.context.compaction.CompactedContext;
import com.elaina.search.ai.runtime.context.compaction.ContextCompactor;
import com.elaina.search.ai.runtime.usage.ModelUsage;
import com.elaina.search.ai.runtime.usage.TaskTokenBudget;
import com.elaina.search.ai.runtime.usage.TokenBudgetExceededException;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.FinishReason;
import dev.langchain4j.model.output.TokenUsage;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AgentLoopTest {

    @Test
    @DisplayName("工具调用结果进入上下文，循环结束后汇总真实用量")
    void should_execute_tool_and_aggregate_usage() {
        ChatModel model = mock(ChatModel.class);
        List<ChatRequest> requests = new CopyOnWriteArrayList<>();
        AtomicInteger calls = new AtomicInteger();
        when(model.chat(any(ChatRequest.class))).thenAnswer(invocation -> {
            requests.add(invocation.getArgument(0));
            if (calls.getAndIncrement() == 0) {
                return toolCallResponse("t1", "echo", "{\"text\":\"hi\"}", new TokenUsage(10, 5, 15));
            }
            return textResponse("done", new TokenUsage(20, 7, 27));
        });
        DemoTools tools = new DemoTools();

        AgentLoopResult result = new AgentLoop().run(AgentLoopRequest.builder()
                .chatModel(model)
                .initialMessages(List.of(UserMessage.from("go")))
                .tools(AgentTools.from(List.of(tools)))
                .maxToolSteps(3)
                .build());

        assertEquals("done", result.content());
        assertEquals(2, result.modelCalls());
        assertEquals(1, result.toolCalls());
        assertEquals(42, result.usage().totalTokens());
        assertEquals(1, tools.calls);
        assertEquals("echo:hi", toolResultText(requests.get(1)));
    }

    @Test
    @DisplayName("工具结果先经过统一策略再进入上下文")
    void should_apply_tool_result_policy() {
        ChatModel model = mock(ChatModel.class);
        List<ChatRequest> requests = new CopyOnWriteArrayList<>();
        AtomicInteger calls = new AtomicInteger();
        when(model.chat(any(ChatRequest.class))).thenAnswer(invocation -> {
            requests.add(invocation.getArgument(0));
            if (calls.getAndIncrement() == 0) {
                return toolCallResponse("t1", "echo", "{\"text\":\"hi\"}", new TokenUsage(1, 1, 2));
            }
            return textResponse("done", new TokenUsage(1, 1, 2));
        });

        new AgentLoop().run(AgentLoopRequest.builder()
                .chatModel(model)
                .initialMessages(List.of(UserMessage.from("go")))
                .tools(AgentTools.from(List.of(new DemoTools())))
                .maxToolSteps(3)
                .toolResultPolicy(request -> new ToolResult("policy:" + request.content(), true, null))
                .build());

        assertEquals("policy:echo:hi", toolResultText(requests.get(1)));
    }

    @Test
    @DisplayName("工具轮次用尽后关闭工具，追加无工具收尾请求")
    void should_finalize_without_tools_after_step_limit() {
        ChatModel model = mock(ChatModel.class);
        List<ChatRequest> requests = new CopyOnWriteArrayList<>();
        AtomicInteger calls = new AtomicInteger();
        when(model.chat(any(ChatRequest.class))).thenAnswer(invocation -> {
            requests.add(invocation.getArgument(0));
            if (calls.getAndIncrement() == 0) {
                return toolCallResponse("t1", "echo", "{\"text\":\"hi\"}", new TokenUsage(1, 1, 2));
            }
            return textResponse("final answer", new TokenUsage(1, 1, 2));
        });

        AgentLoopResult result = new AgentLoop().run(AgentLoopRequest.builder()
                .chatModel(model)
                .initialMessages(List.of(UserMessage.from("go")))
                .tools(AgentTools.from(List.of(new DemoTools())))
                .maxToolSteps(1)
                .finalizationInstruction("请直接输出结果")
                .build());

        assertEquals("final answer", result.content());
        assertEquals(AgentStopReason.FINALIZED, result.stopReason());
        assertEquals(2, requests.size());
        assertTrue(requests.get(1).toolSpecifications() == null
                || requests.get(1).toolSpecifications().isEmpty());
        assertTrue(containsUserText(requests.get(1).messages(), "请直接输出结果"));
    }

    @Test
    @DisplayName("开启上下文压缩后仍能继续追加消息，不会因不可变列表中断")
    void should_keep_loop_running_after_compaction() {
        ChatModel model = mock(ChatModel.class);
        AtomicInteger calls = new AtomicInteger();
        when(model.chat(any(ChatRequest.class))).thenAnswer(invocation -> {
            if (calls.getAndIncrement() == 0) {
                return toolCallResponse("t1", "echo", "{\"text\":\"hi\"}", new TokenUsage(1, 1, 2));
            }
            return textResponse("done", new TokenUsage(1, 1, 2));
        });

        AgentLoopResult result = new AgentLoop().run(AgentLoopRequest.builder()
                .chatModel(model)
                .initialMessages(List.of(UserMessage.from("go"), UserMessage.from("keep going")))
                .tools(AgentTools.from(List.of(new DemoTools())))
                .maxToolSteps(3)
                .contextMaxTokens(20)
                .build());

        assertEquals("done", result.content());
        assertEquals(AgentStopReason.COMPLETED, result.stopReason());
    }

    @Test
    @DisplayName("把最后一次调用的结束原因带回给调用方")
    void should_propagate_finish_reason() {
        ChatModel model = mock(ChatModel.class);
        when(model.chat(any(ChatRequest.class))).thenReturn(ChatResponse.builder()
                .aiMessage(AiMessage.from("partial"))
                .finishReason(FinishReason.LENGTH)
                .build());

        AgentLoopResult result = new AgentLoop().run(AgentLoopRequest.builder()
                .chatModel(model)
                .initialMessages(List.of(UserMessage.from("go")))
                .build());

        assertEquals(FinishReason.LENGTH, result.finishReason());
    }

    @Test
    @DisplayName("token 预算超限时立即停止后续模型调用")
    void should_stop_when_token_budget_exceeded() {
        ChatModel model = mock(ChatModel.class);
        when(model.chat(any(ChatRequest.class)))
                .thenReturn(textResponse("done", new TokenUsage(100, 0, 100)));

        TaskTokenBudget budget = new TaskTokenBudget(10);

        assertThrows(TokenBudgetExceededException.class, () -> new AgentLoop().run(
                AgentLoopRequest.builder()
                        .chatModel(model)
                        .initialMessages(List.of(UserMessage.from("go")))
                        .budget(budget)
                        .build()));
        assertEquals(100, budget.usedTokens());
    }

    @Test
    @DisplayName("上下文压缩产生的摘要用量计入任务预算")
    void should_count_compaction_usage_in_budget() {
        ChatModel model = mock(ChatModel.class);
        AtomicInteger calls = new AtomicInteger();
        when(model.chat(any(ChatRequest.class))).thenAnswer(invocation -> {
            if (calls.getAndIncrement() == 0) {
                return toolCallResponse("t1", "echo", "{\"text\":\"hi\"}", new TokenUsage(1, 1, 2));
            }
            return textResponse("done", new TokenUsage(1, 1, 2));
        });
        List<ChatMessage> initial = List.of(UserMessage.from("go"), UserMessage.from("keep going"));
        ContextCompactor compactor = mock(ContextCompactor.class);
        when(compactor.compact(any()))
                .thenReturn(new CompactedContext(initial, true, 100, 50,
                        new ModelUsage(10, 5, 15, 0, 0)))
                .thenReturn(new CompactedContext(initial, false, 50, 50));
        TaskTokenBudget budget = new TaskTokenBudget(1_000);

        new AgentLoop().run(AgentLoopRequest.builder()
                .chatModel(model)
                .initialMessages(initial)
                .tools(AgentTools.from(List.of(new DemoTools())))
                .maxToolSteps(3)
                .contextMaxTokens(10)
                .compactor(compactor)
                .budget(budget)
                .build());

        // 两次模型调用各 2 token，压缩一次 15 token
        assertEquals(19, budget.usedTokens());
    }

    private ChatResponse toolCallResponse(String id, String name, String arguments, TokenUsage usage) {
        return ChatResponse.builder()
                .aiMessage(AiMessage.builder().toolExecutionRequests(List.of(
                        ToolExecutionRequest.builder().id(id).name(name).arguments(arguments).build())).build())
                .tokenUsage(usage)
                .build();
    }

    private ChatResponse textResponse(String text, TokenUsage usage) {
        return ChatResponse.builder()
                .aiMessage(AiMessage.from(text))
                .tokenUsage(usage)
                .build();
    }

    private String toolResultText(ChatRequest request) {
        for (ChatMessage message : request.messages()) {
            if (message instanceof ToolExecutionResultMessage resultMessage) {
                return resultMessage.text();
            }
        }
        return null;
    }

    private boolean containsUserText(List<ChatMessage> messages, String text) {
        for (ChatMessage message : messages) {
            if (message instanceof UserMessage userMessage && text.equals(userMessage.singleText())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 测试工具：返回可预测的文本。
     */
    static final class DemoTools {

        private int calls;

        @Tool("回显文本")
        public String echo(@P("文本") String text) {
            calls++;
            return "echo:" + text;
        }
    }
}
