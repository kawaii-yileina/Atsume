package com.elaina.search.ai.trace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import com.elaina.search.utils.text.JsonUtils;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ToolChoice;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 请求快照编码测试：消息类型、工具调用与工具声明都要变成可读 JSON。
 *
 * @author elaina
 */
class LlmCallPayloadsTest {

    private final LlmCallRedactor redactor = new LlmCallRedactor();

    @Test
    @DisplayName("完整请求编码包含系统、用户、模型、工具结果和思考内容")
    void should_encode_all_message_types() {
        ToolExecutionRequest toolRequest = ToolExecutionRequest.builder()
                .id("call-1")
                .name("fetchPage")
                .arguments("{\"url\":\"https://example.com/list\"}")
                .build();
        ChatRequest request = ChatRequest.builder()
                .modelName("doctor-model")
                .temperature(0.2)
                .toolChoice(ToolChoice.AUTO)
                .messages(List.of(
                        SystemMessage.from("系统提示"),
                        UserMessage.from("抓取列表页"),
                        AiMessage.builder().thinking("先抓列表").build(),
                        AiMessage.builder().toolExecutionRequests(List.of(toolRequest)).build(),
                        ToolExecutionResultMessage.from(toolRequest, "<html>列表</html>")))
                .build();

        String json = LlmCallPayloads.encodeRequest(request, redactor);

        assertTrue(json.contains("\"model\":\"doctor-model\""));
        assertTrue(json.contains("\"type\":\"system\""));
        assertTrue(json.contains("\"type\":\"user\""));
        assertTrue(json.contains("\"thinking\":\"先抓列表\""));
        assertTrue(json.contains("\"name\":\"fetchPage\""));
        assertTrue(json.contains("\"type\":\"tool\""));
        assertTrue(json.contains("<html>列表</html>"));
        assertEquals("doctor-model", JsonUtils.readTree(json).get("model").asText());
    }

    @Test
    @DisplayName("工具调用参数中的密钥被脱敏")
    void should_redact_tool_arguments() {
        ToolExecutionRequest toolRequest = ToolExecutionRequest.builder()
                .id("call-1")
                .name("fetchPage")
                .arguments("{\"Authorization\":\"Bearer secret-token-123456\"}")
                .build();

        String json = LlmCallPayloads.encodeToolCalls(List.of(toolRequest), redactor);

        assertFalse(json.contains("secret-token-123456"));
        assertTrue(json.contains(LlmCallRedactor.MASK));
    }

    @Test
    @DisplayName("没有工具调用时不写空数组")
    void should_return_null_without_tool_calls() {
        assertNull(LlmCallPayloads.encodeToolCalls(List.of(), redactor));
        assertNull(LlmCallPayloads.encodeToolCalls(null, redactor));
    }
}
