package com.elaina.search.controller.agent;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

import com.elaina.search.ai.agent.AgentChatResponse;
import com.elaina.search.ai.agent.AgentChatService;
import com.elaina.search.ai.agent.AgentSessionService;
import com.elaina.search.ai.trace.LlmCallContext;
import com.elaina.search.ai.trace.LlmCallScope;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.entity.ai.ChatMessageEntity;
import com.elaina.search.model.vo.ai.ChatMessageVO;
import com.elaina.search.model.vo.user.AgentSessionVO;
import com.elaina.search.utils.text.JsonUtils;

import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.service.TokenStream;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * AI 助手对话接口：流式对话、同步对话、会话列表与历史消息。
 * 所有能力都在本地 Java 内完成。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/agent")
@RequiredArgsConstructor
@Slf4j
public class AgentController {

    /**
     * 流式对话最长等待时间，覆盖多轮工具调用的耗时。
     */
    private static final long STREAM_TIMEOUT_MILLIS = TimeUnit.MINUTES.toMillis(10);

    private final AgentChatService agentChatService;

    private final AgentSessionService agentSessionService;

    @PostMapping("/chat")
    public BaseResponse<AgentChatResponse> chat(@RequestBody @Valid ChatRequest body) {
        return ResultUtils.success(agentChatService.chat(body.sessionId(), body.message()));
    }

    @PostMapping("/chat/stream")
    public SseEmitter chatStream(@RequestBody @Valid ChatRequest body) {
        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MILLIS);
        String sessionKey = body.sessionId();
        try {
            TokenStream stream = agentChatService.prepareAndStream(sessionKey, body.message());
            try (LlmCallScope.Handle ignored = LlmCallScope.open(LlmCallContext.chat(sessionKey))) {
                stream.onPartialResponse(text -> send(emitter, "delta", text))
                        .onToolExecuted(execution -> send(emitter, "tool",
                                execution.request() == null ? "" : execution.request().name()))
                        .onCompleteResponse(response -> completeStream(emitter, sessionKey, response, body.message()))
                        .onError(error -> failStream(emitter, sessionKey, error))
                        .start();
            }
        } catch (BusinessException e) {
            // 模型未配置等业务异常通过 SSE error 事件返回，避免前端拿到无响应的连接。
            send(emitter, "error", e.getMessage());
            emitter.complete();
        } catch (RuntimeException e) {
            log.error("agent stream start failed, sessionKey={}", sessionKey, e);
            send(emitter, "error", "AI 对话启动失败，请稍后重试");
            emitter.complete();
        }
        return emitter;
    }

    @GetMapping("/sessions")
    public BaseResponse<List<AgentSessionVO>> sessions() {
        return ResultUtils.success(agentSessionService.listSessions());
    }

    @GetMapping("/session/{sessionKey}/messages")
    public BaseResponse<List<ChatMessageVO>> messages(@PathVariable String sessionKey) {
        List<ChatMessageVO> messages = agentSessionService.getMessages(sessionKey).stream()
                .map(this::toVo)
                .toList();
        return ResultUtils.success(messages);
    }

    @DeleteMapping("/session/{sessionKey}")
    public BaseResponse<Boolean> deleteSession(@PathVariable String sessionKey) {
        return ResultUtils.success(agentSessionService.deleteSession(sessionKey));
    }

    /**
     * 流正常结束：补齐兜底回复、落库 AI 展示消息并发送 done 事件。
     */
    private void completeStream(SseEmitter emitter, String sessionKey, ChatResponse response, String userMessage) {
        String reply = response != null && response.aiMessage() != null
                ? response.aiMessage().text() : "";
        if (reply == null || reply.isBlank()) {
            reply = agentChatService.generateFallbackReply(sessionKey, userMessage);
        }
        if (reply == null || reply.isBlank()) {
            reply = "这一轮没有生成有效回复，请换个问法再试。";
        }
        List<AgentChatResponse.ResultBlock> blocks = agentChatService.drainBlocks(sessionKey);
        try {
            agentChatService.persistAiDisplay(sessionKey, reply, JsonUtils.toJson(blocks));
            AgentChatResponse payload = new AgentChatResponse("ai", reply, blocks);
            send(emitter, "done", JsonUtils.toJson(payload));
        } finally {
            emitter.complete();
        }
    }

    /**
     * 流异常：清理本轮展示块并告知前端失败原因。
     */
    private void failStream(SseEmitter emitter, String sessionKey, Throwable error) {
        agentChatService.cleanupOnError(sessionKey);
        log.warn("agent stream failed, sessionKey={}, reason={}", sessionKey,
                error == null ? "未知错误" : error.getMessage());
        send(emitter, "error", "AI 对话失败，请稍后重试");
        emitter.complete();
    }

    /**
     * 发送 SSE 事件；连接已断开时静默结束，不再抛给模型回调线程。
     */
    private void send(SseEmitter emitter, String event, String data) {
        try {
            emitter.send(SseEmitter.event().name(event).data(data == null ? "" : data));
        } catch (IOException | IllegalStateException e) {
            log.debug("agent sse send failed, event={}, reason={}", event, e.getMessage());
            emitter.complete();
        }
    }

    private ChatMessageVO toVo(ChatMessageEntity entity) {
        return ChatMessageVO.builder()
                .role(entity.getRole())
                .content(entity.getContent())
                .blocks(entity.getBlocks())
                .createTime(entity.getCreateTime())
                .build();
    }

    /**
     * 对话请求：sessionId 由前端生成，message 限制 500 字，避免一次塞入过长文本。
     */
    public record ChatRequest(
            @NotBlank(message = "会话标识不能为空")
            @Size(max = 128, message = "会话标识过长") String sessionId,
            @NotBlank(message = "消息不能为空")
            @Size(max = 500, message = "消息最长 500 字") String message) {
    }
}
