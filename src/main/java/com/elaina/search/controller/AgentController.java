package com.elaina.search.controller;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import com.elaina.search.ai.AgentChatResponse;
import com.elaina.search.ai.AgentChatService;
import com.elaina.search.ai.AgentSessionService;
import com.elaina.search.ai.TerminalTools;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.utils.JsonUtils;
import com.elaina.search.utils.ThinkTagUtils;
import com.elaina.search.config.AiProperties;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.manager.RateLimiterManager;
import com.elaina.search.model.entity.ChatMessageEntity;
import com.elaina.search.model.vo.AgentSessionVO;
import com.elaina.search.model.vo.LoginUserVO;
import com.elaina.search.service.UserService;
import com.elaina.search.utils.NetUtils;

import com.fasterxml.jackson.core.JsonProcessingException;
import dev.langchain4j.service.TokenStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.elaina.search.utils.JsonUtils;

/**
 * AI 智能体会话接口（/agent 独立入口，与 /search 完全解耦）
 * <p>对话走 SSE 流式（事件：delta 增量文本 / tool 工具提示 / done 完成 / error 异常）；
 * 会话管理委托 AgentSessionService（架构守卫：不直访 mapper）。</p>
 *
 * @author elaina
 */
@RestController
@RequestMapping("/agent")
@Slf4j
@RequiredArgsConstructor
@Validated
public class AgentController {

    private final AgentChatService agentChatService;

    private final AgentSessionService agentSessionService;

    private final UserService userService;

    private final RateLimiterManager rateLimiterManager;

    /**
     * 对话请求体
     */
    @Data
    public static class AgentChatRequest {
        @NotBlank(message = "会话 id 不能为空")
        private String sessionId;

        @NotBlank(message = "消息不能为空")
        private String message;
    }

    /**
     * 流式对话（限流：每 IP 每分钟 10 次）
     * 事件流：
     *  delta：回复增量文本
     *  tool：工具调用提示（展示"正在搜索"）
     *  done：完成，data 为完整 AgentChatResponse JSON（含结果块）
     *  error：异常提示文本
     *
     */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chatStream(@RequestBody AgentChatRequest chatRequest,
                                 HttpServletRequest request) {
        rateLimiterManager.checkRate(NetUtils.getClientIp(request), "agent-chat",
                AiProperties.RATE_LIMIT_AGENT_PER_MINUTE / 60.0);
        ThrowUtils.throwIf(chatRequest.getMessage().length() > 500,
                ErrorCode.PARAMS_ERROR, "消息最长 500 字");
        LoginUserVO loginUser = userService.getLoginUser(request);
        Long userId = loginUser == null ? null : loginUser.getId();
        String sessionKey = chatRequest.getSessionId();
        String message = chatRequest.getMessage();

        // 5 分钟：GLM 多轮工具往返 + 爬虫源耗时可能超过 2 分钟，120s 会误伤正常请求
        SseEmitter emitter = new SseEmitter(300_000L);
        // 超时/断开清场：防止结果缓存泄漏与后台任务残留
        final String streamSessionKey = sessionKey;
        emitter.onTimeout(() -> agentChatService.cleanupOnError(streamSessionKey));
        emitter.onError(e -> agentChatService.cleanupOnError(streamSessionKey));

        if (!agentChatService.isAiAvailable()) {
            sendDone(emitter, fallbackResponse());
            return emitter;
        }

        // 流式全文累积：所见即所得，完成后整体落库（用户在流式中看到的全部 AI 文本都保留）
        StringBuilder accumulated = new StringBuilder();
        // 推理模型内联 think 块剥离（流式状态机）：思考内容绝不展示、也不计入正文
        ThinkTagUtils.LeadingThinkTagStripper thinkStripper = new ThinkTagUtils.LeadingThinkTagStripper();
        // 终止型工具结果：写操作已生效时的最终答复来源
        AtomicReference<String> terminalToolResult = new AtomicReference<>();

        try {
            TokenStream tokenStream = agentChatService.prepareAndStream(sessionKey, message, userId);
            tokenStream
                    // 增量文本：剥离 think 后推送前端 + 服务端累积
                    .onPartialResponse(delta -> {
                        String safe = thinkStripper.push(delta);
                        if (!safe.isEmpty()) {
                            accumulated.append(safe);
                            sendEvent(emitter, "delta", safe);
                        }
                    })
                    // 工具调用提示（前端展示"正在搜索"），并记录终止型工具结果用于空回复兜底
                    .onToolExecuted(tool -> {
                        sendEvent(emitter, "tool",
                                tool.request() == null ? "search" : tool.request().name());
                        if (tool.request() != null && TerminalTools.isTerminal(tool.request().name())
                                && StringUtils.isNotBlank(tool.result())) {
                            terminalToolResult.set(tool.result());
                        }
                    })
                    // 完成：以累积全文落库（清理多余空行），结果块一并持久化（Jackson 序列化，兼容 record 类型）
                    .onCompleteResponse(response -> {
                        String tail = thinkStripper.flush();
                        if (!tail.isEmpty()) {
                            accumulated.append(tail);
                        }
                        String reply = accumulated.isEmpty()
                                ? cleanReply(ThinkTagUtils.stripLeadingThinkBlock(
                                        StringUtils.defaultString(response.aiMessage().text())))
                                : cleanReply(accumulated.toString());
                        // 空回复兜底 1：终止型工具结果直接作为答复（写操作已生效，不再问模型）
                        if (reply.isBlank() && StringUtils.isNotBlank(terminalToolResult.get())) {
                            reply = cleanReply(terminalToolResult.get());
                            log.info("agent empty reply recovered from terminal tool, sessionKey={}", sessionKey);
                        }
                        // 空回复兜底 2：基于已有工具结果返回
                        if (reply.isBlank()) {
                            log.warn("agent empty reply, sessionKey={}, finishReason={}, thinkingLen={}, toolCalls={}",
                                    sessionKey, response.finishReason(),
                                    response.aiMessage().thinking() == null
                                            ? 0 : response.aiMessage().thinking().length(),
                                    response.aiMessage().toolExecutionRequests() == null
                                            ? 0 : response.aiMessage().toolExecutionRequests().size());
                            reply = cleanReply(agentChatService.generateFallbackReply(sessionKey, message));
                        }
                        if (reply.isBlank()) {
                            reply = "抱歉，本轮未生成有效回复，请重试或换个更简单的问法。";
                        }
                        log.info("agent stream complete, sessionKey={}, finishReason={}, tokenUsage={}",
                                sessionKey, response.finishReason(), response.tokenUsage());
                        List<AgentChatResponse.ResultBlock> blocks = agentChatService.drainBlocks(sessionKey);
                        try {
                            String blocksJson = JsonUtils.toJson(blocks);
                            agentChatService.persistAiDisplay(sessionKey, reply, blocksJson);
                            sendDone(emitter, new AgentChatResponse("ai", reply, blocks));
                        } catch (RuntimeException e) {
                            log.warn("agent blocks serialize failed, sessionKey={}", sessionKey, e);
                            agentChatService.persistAiDisplay(sessionKey, reply, null);
                            sendDone(emitter, new AgentChatResponse("ai", reply, List.of()));
                        }
                    })
                    .onError(throwable -> {
                        log.warn("agent stream failed, sessionKey={}", sessionKey, throwable);
                        agentChatService.cleanupOnError(sessionKey);
                        sendEvent(emitter, "error", "AI 回复中断，请重试");
                        emitter.complete();
                    })
                    .start();
        } catch (Exception e) {
            // 记忆准备阶段异常
            log.warn("agent stream init failed, sessionKey={}", sessionKey, e);
            agentChatService.cleanupOnError(sessionKey);
            sendDone(emitter, fallbackResponse());
        }
        return emitter;
    }

    /**
     * 我的会话列表（登录用户视角）
     */
    @GetMapping("/sessions")
    public BaseResponse<List<AgentSessionVO>> listSessions(HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        return ResultUtils.success(agentSessionService.listSessions(loginUser.getId()));
    }

    /**
     * 会话消息记录（匿名会话靠持有 sessionKey 授权；登录会话仅本人）
     */
    @GetMapping("/session/{sessionKey}/messages")
    public BaseResponse<List<ChatMessageEntity>> listMessages(@PathVariable String sessionKey,
                                                              HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUser(request);
        Long userId = loginUser == null ? null : loginUser.getId();
        return ResultUtils.success(agentSessionService.getMessages(sessionKey, userId));
    }

    /**
     * 删除会话（仅本人）
     */
    @DeleteMapping("/session/{sessionKey}")
    public BaseResponse<Boolean> deleteSession(@PathVariable String sessionKey,
                                               HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        return ResultUtils.success(agentSessionService.deleteSession(sessionKey, loginUser.getId()));
    }

    // ==================== 私有方法 ====================

    private AgentChatResponse fallbackResponse() {
        return new AgentChatResponse("fallback",
                "AI 智能体未启用（需要配置 nexus.ai.enabled=true 并配置模型 Key），"
                        + "请使用普通搜索，或联系管理员开启 AI 能力。",
                List.of());
    }

    /**
     * 回复文本清理：去首尾空白、压缩 3 个以上连续换行（模型工具轮次间常输出整段空行）
     */
    private String cleanReply(String text) {
        if (text == null) {
            return "";
        }
        return text.strip().replaceAll("\n{3,}", "\n\n");
    }

    /**
     * 发送完成事件（data 为完整响应 JSON；用 Jackson 序列化——Hutool 不识别 record 访问器，
     * 会导致 WebResult 等记录类型字段全部变空串）
     */
    private void sendDone(SseEmitter emitter, AgentChatResponse response) {
        try {
            emitter.send(SseEmitter.event().name("done")
                    .data(JsonUtils.toJson(response), MediaType.APPLICATION_JSON));
            emitter.complete();
        } catch (IOException e) {
            emitter.completeWithError(e);
        }
    }

    /**
     * 安全发送单个事件（客户端断开时不抛出干扰主流程）
     */
    private void sendEvent(SseEmitter emitter, String eventName, String data) {
        try {
            emitter.send(SseEmitter.event().name(eventName).data(data));
        } catch (IOException e) {
            // 客户端断开：交由容器终止连接
        }
    }
}
