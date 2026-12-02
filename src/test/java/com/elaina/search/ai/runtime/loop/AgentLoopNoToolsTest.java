package com.elaina.search.ai.runtime.loop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Agent 循环的无工具路径测试：单轮生成不应被当成“工具轮次用尽”。
 *
 * @author elaina
 */
class AgentLoopNoToolsTest {

    @Test
    @DisplayName("没有工具时只调用一次模型，并以普通完成结束")
    void should_call_model_once_without_tools() {
        ChatModel model = mock(ChatModel.class);
        when(model.chat(any(ChatRequest.class))).thenReturn(ChatResponse.builder()
                .aiMessage(AiMessage.from("完整脚本"))
                .tokenUsage(new TokenUsage(10, 5, 15))
                .build());

        AgentLoopResult result = new AgentLoop().run(AgentLoopRequest.builder()
                .chatModel(model)
                .initialMessages(List.of(UserMessage.from("写脚本")))
                .finalizationInstruction("工具轮次已用完")
                .build());

        assertEquals("完整脚本", result.content());
        assertEquals(AgentStopReason.COMPLETED, result.stopReason());
        assertEquals(1, result.modelCalls());

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(model).chat(captor.capture());
        assertEquals(1, captor.getValue().messages().size());
        assertEquals(15, result.usage().totalTokens());
    }

    @Test
    @DisplayName("无工具输出为空时重试一次，仍为空则标记无输出")
    void should_retry_empty_output_once_without_tools() {
        ChatModel model = mock(ChatModel.class);
        when(model.chat(any(ChatRequest.class))).thenReturn(ChatResponse.builder()
                .aiMessage(AiMessage.from(""))
                .build());

        AgentLoopResult result = new AgentLoop().run(AgentLoopRequest.builder()
                .chatModel(model)
                .initialMessages(List.of(UserMessage.from("写脚本")))
                .build());

        assertEquals(AgentStopReason.EMPTY_OUTPUT, result.stopReason());
        assertEquals(2, result.modelCalls());
    }

    @Test
    @DisplayName("工具名筛选只保留允许的工具")
    void should_select_tools_by_name() {
        List<AgentTool> tools = AgentTools.from(List.of(new DemoTools()));
        List<AgentTool> selected = AgentTools.select(tools, java.util.Set.of("echo"));

        assertEquals(1, selected.size());
        assertEquals("echo", selected.get(0).specification().name());
        assertThrows(UnsupportedOperationException.class,
                () -> selected.add(tools.get(0)));
    }

    /**
     * 测试工具：提供两个可筛选的方法。
     */
    static final class DemoTools {

        @Tool("回显文本")
        public String echo(@P("文本") String text) {
            return text;
        }

        @Tool("另一个工具")
        public String other(@P("文本") String text) {
            return text;
        }
    }
}
