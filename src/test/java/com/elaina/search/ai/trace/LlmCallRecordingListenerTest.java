package com.elaina.search.ai.trace;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;
import java.util.Map;

import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.model.entity.ai.LlmCallLog;
import com.elaina.search.model.enums.LlmCallStatusEnum;
import com.elaina.search.service.ai.LlmCallLogService;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.ModelProvider;
import dev.langchain4j.model.chat.listener.ChatModelErrorContext;
import dev.langchain4j.model.chat.listener.ChatModelRequestContext;
import dev.langchain4j.model.chat.listener.ChatModelResponseContext;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.FinishReason;
import dev.langchain4j.model.output.TokenUsage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 模型调用监听器测试：成功、失败、无请求阶段、持久化异常和关闭开关都要按约定处理。
 *
 * @author elaina
 */
class LlmCallRecordingListenerTest {

    private LlmCallLogService logService;

    private LlmCallRecordingListener listener;

    @BeforeEach
    void setUp() {
        logService = mock(LlmCallLogService.class);
        listener = new LlmCallRecordingListener(logService, new LlmCallRedactor(), LlmRole.DOCTOR, true);
    }

    @Test
    @DisplayName("成功调用保存请求、响应、思考内容、工具调用与真实用量")
    void should_persist_successful_call() {
        ChatRequest request = request("抓取列表页");
        listener.onRequest(new ChatModelRequestContext(request, ModelProvider.OPEN_AI, Map.of()));
        ToolExecutionRequest toolRequest = ToolExecutionRequest.builder()
                .id("call-1").name("fetchPage").arguments("{\"url\":\"https://example.com\"}")
                .build();
        ChatResponse response = ChatResponse.builder()
                .modelName("doctor-model")
                .aiMessage(AiMessage.builder()
                        .text("已抓取")
                        .thinking("先看列表页")
                        .toolExecutionRequests(List.of(toolRequest))
                        .build())
                .tokenUsage(new TokenUsage(100, 20))
                .finishReason(FinishReason.TOOL_EXECUTION)
                .build();

        listener.onResponse(new ChatModelResponseContext(
                response, request, ModelProvider.OPEN_AI, Map.of()));

        LlmCallLog log = capture();
        assertEquals(LlmCallStatusEnum.SUCCESS.getValue(), log.getStatus());
        assertEquals(LlmRole.DOCTOR.getValue(), log.getRole());
        assertEquals("doctor-model", log.getModel());
        assertEquals("已抓取", log.getResponseText());
        assertEquals("先看列表页", log.getResponseThinking());
        assertTrue(log.getToolCallsJson().contains("fetchPage"));
        assertTrue(log.getRequestJson().contains("抓取列表页"));
        assertEquals(100, log.getTokensInput());
        assertEquals(20, log.getTokensOutput());
        assertEquals(120, log.getTokensTotal());
        assertEquals("TOOL_EXECUTION", log.getFinishReason());
        assertNotNull(log.getRequestTime());
        assertNotNull(log.getCompleteTime());
        assertTrue(log.getDurationMs() >= 0);
    }

    @Test
    @DisplayName("调用期间打开的作用域写入任务、修订、轮次和步骤")
    void should_persist_scope() {
        ChatRequest request = request("生成脚本");
        ChatResponse response = ChatResponse.builder()
                .aiMessage(AiMessage.from("完成"))
                .build();
        try (LlmCallScope.Handle ignored = LlmCallScope.open(LlmCallContext
                .scriptTask(7L, 2)
                .withRevision(11L)
                .withStep(2, com.elaina.search.script.doctor.pipeline.graph.ScriptPipelineNodeId
                        .GENERATE.getName()))) {
            listener.onRequest(new ChatModelRequestContext(request, ModelProvider.OPEN_AI, Map.of()));
            listener.onResponse(new ChatModelResponseContext(
                    response, request, ModelProvider.OPEN_AI, Map.of()));
        }

        LlmCallLog log = capture();
        assertEquals(LlmCallScopeType.SCRIPT_TASK.getValue(), log.getScopeType());
        assertEquals(7L, log.getTaskId());
        assertEquals(11L, log.getRevisionId());
        assertEquals(2, log.getRoundNo());
        assertEquals(com.elaina.search.script.doctor.pipeline.graph.ScriptPipelineNodeId
                .GENERATE.getName(), log.getStepId());
    }

    @Test
    @DisplayName("失败调用保存异常类型与脱敏后的异常信息")
    void should_persist_error() {
        ChatRequest request = request("检索");
        listener.onRequest(new ChatModelRequestContext(request, ModelProvider.OPEN_AI, Map.of()));

        listener.onError(new ChatModelErrorContext(
                new IllegalStateException("Authorization: Bearer secret-token-123456"),
                request, ModelProvider.OPEN_AI, Map.of()));

        LlmCallLog log = capture();
        assertEquals(LlmCallStatusEnum.ERROR.getValue(), log.getStatus());
        assertEquals("IllegalStateException", log.getErrorType());
        assertTrue(log.getErrorMessage().contains(LlmCallRedactor.MASK));
        assertFalse(log.getErrorMessage().contains("secret-token-123456"));
    }

    @Test
    @DisplayName("缺少请求阶段记录时仍能保存响应")
    void should_persist_response_without_request_phase() {
        ChatRequest request = request("补全");
        ChatResponse response = ChatResponse.builder().aiMessage(AiMessage.from("结果")).build();

        listener.onResponse(new ChatModelResponseContext(
                response, request, ModelProvider.OPEN_AI, Map.of()));

        LlmCallLog log = capture();
        assertEquals("结果", log.getResponseText());
        assertEquals(0L, log.getDurationMs());
    }

    @Test
    @DisplayName("审计写入失败不能影响模型调用")
    void should_swallow_persist_failure() {
        doThrow(new IllegalStateException("database is locked")).when(logService).save(any());
        ChatRequest request = request("生成");
        ChatResponse response = ChatResponse.builder().aiMessage(AiMessage.from("完成")).build();

        listener.onRequest(new ChatModelRequestContext(request, ModelProvider.OPEN_AI, Map.of()));
        assertDoesNotThrow(() -> listener.onResponse(new ChatModelResponseContext(
                response, request, ModelProvider.OPEN_AI, Map.of())));
    }

    @Test
    @DisplayName("关闭审计后不写任何记录")
    void should_skip_when_disabled() {
        LlmCallRecordingListener disabled = new LlmCallRecordingListener(
                logService, new LlmCallRedactor(), LlmRole.DOCTOR, false);
        ChatRequest request = request("生成");
        ChatResponse response = ChatResponse.builder().aiMessage(AiMessage.from("完成")).build();

        disabled.onRequest(new ChatModelRequestContext(request, ModelProvider.OPEN_AI, Map.of()));
        disabled.onResponse(new ChatModelResponseContext(
                response, request, ModelProvider.OPEN_AI, Map.of()));

        verifyNoInteractions(logService);
    }

    private ChatRequest request(String text) {
        return ChatRequest.builder()
                .modelName("doctor-model")
                .messages(List.of(UserMessage.from(text)))
                .build();
    }

    private LlmCallLog capture() {
        ArgumentCaptor<LlmCallLog> captor = ArgumentCaptor.forClass(LlmCallLog.class);
        verify(logService).save(captor.capture());
        return captor.getValue();
    }
}
