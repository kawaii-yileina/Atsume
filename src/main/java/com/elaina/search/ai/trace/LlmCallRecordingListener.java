package com.elaina.search.ai.trace;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.ai.runtime.usage.ModelUsage;
import com.elaina.search.model.entity.ai.LlmCallLog;
import com.elaina.search.model.enums.LlmCallStatusEnum;
import com.elaina.search.service.ai.LlmCallLogService;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.listener.ChatModelErrorContext;
import dev.langchain4j.model.chat.listener.ChatModelListener;
import dev.langchain4j.model.chat.listener.ChatModelRequestContext;
import dev.langchain4j.model.chat.listener.ChatModelResponseContext;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;

import org.apache.commons.lang3.StringUtils;
import lombok.extern.slf4j.Slf4j;

/**
 * 模型调用监听器：把每次调用的请求、响应、思考内容、工具调用和用量写入审计表。
 *
 * 监听器挂在 LangChain4j 模型实例上，AiServices 的工具循环、自研 AgentLoop、
 * 单轮补全（审核、画像、摘要、重排）都会经过这里，不需要在每个业务入口重复记录。
 *
 * 记录失败不能影响模型调用本身：所有异常都在这里吞掉并写日志，
 * 数据库锁冲突或磁盘异常不会让一次已经成功的生成失败。
 *
 * @author elaina
 */
@Slf4j
public class LlmCallRecordingListener implements ChatModelListener {

    /**
     * 等待响应的调用内存上限；TTL 清理后仍超过这个数量时，按请求时间丢弃最旧的记录，
     * 避免调用量异常或流式配对中断时长期持有请求对象。
     */
    private static final int MAX_PENDING_CALLS = 256;

    /**
     * 等待响应的最长保留时间；超过这个时间的记录不再与响应配对。
     */
    private static final Duration PENDING_TTL = Duration.ofMinutes(10);

    private final LlmCallLogService logService;

    private final LlmCallRedactor redactor;

    private final LlmRole role;

    private final boolean enabled;

    /**
     * 请求对象到起始时间的映射。
     *
     * LangChain4j 的监听属性是不可变副本，无法在请求阶段写入时间戳再在响应阶段读出；
     * 这里按请求对象身份配对。使用 IdentityHashMap，避免两条内容相同但实际不同的请求互相覆盖。
     */
    private final Map<ChatRequest, PendingCall> pending =
            Collections.synchronizedMap(new IdentityHashMap<>());

    public LlmCallRecordingListener(LlmCallLogService logService, LlmCallRedactor redactor,
                                    LlmRole role, boolean enabled) {
        this.logService = logService;
        this.redactor = redactor;
        this.role = role;
        this.enabled = enabled;
    }

    @Override
    public void onRequest(ChatModelRequestContext context) {
        if (!enabled || context == null || context.chatRequest() == null) {
            return;
        }
        try {
            evictStale();
            pending.put(context.chatRequest(), new PendingCall(
                    LlmCallScope.current(), System.nanoTime(), LocalDateTime.now()));
        } catch (RuntimeException e) {
            log.debug("llm call trace start failed, role={}, reason={}",
                    roleValue(), e.getMessage());
        }
    }

    @Override
    public void onResponse(ChatModelResponseContext context) {
        if (!enabled || context == null || context.chatRequest() == null) {
            return;
        }
        ChatRequest request = context.chatRequest();
        PendingCall call = removePending(request);
        try {
            persistSuccess(request, context.chatResponse(), call);
        } catch (RuntimeException e) {
            log.warn("llm call trace persist failed, role={}", roleValue(), e);
        }
    }

    @Override
    public void onError(ChatModelErrorContext context) {
        if (!enabled || context == null || context.chatRequest() == null) {
            return;
        }
        ChatRequest request = context.chatRequest();
        PendingCall call = removePending(request);
        try {
            persistError(request, context.error(), call);
        } catch (RuntimeException e) {
            log.warn("llm call trace persist failed, role={}", roleValue(), e);
        }
    }

    private void persistSuccess(ChatRequest request, ChatResponse response, PendingCall call) {
        LlmCallLog log = newLog(request, call, LlmCallStatusEnum.SUCCESS);
        if (response != null) {
            log.setModel(StringUtils.firstNonBlank(response.modelName(), request.modelName()));
            log.setFinishReason(response.finishReason() == null
                    ? null : response.finishReason().name());
            AiMessage aiMessage = response.aiMessage();
            if (aiMessage != null) {
                String text = redactor.apply(aiMessage.text());
                log.setResponseText(text);
                log.setResponseChars(text == null ? 0 : text.length());
                log.setResponseThinking(redactor.apply(aiMessage.thinking()));
                log.setToolCallsJson(safeToolCalls(aiMessage.toolExecutionRequests()));
            }
            applyUsage(log, ModelUsage.from(response.tokenUsage()));
        }
        logService.save(log);
    }

    private void persistError(ChatRequest request, Throwable error, PendingCall call) {
        LlmCallLog log = newLog(request, call, LlmCallStatusEnum.ERROR);
        log.setModel(request.modelName());
        if (error != null) {
            log.setErrorType(error.getClass().getSimpleName());
            log.setErrorMessage(redactor.apply(StringUtils.defaultIfBlank(
                    error.getMessage(), error.getClass().getSimpleName())));
        }
        logService.save(log);
    }

    private LlmCallLog newLog(ChatRequest request, PendingCall call, LlmCallStatusEnum status) {
        LlmCallLog log = new LlmCallLog();
        // 配对失败时不读取当前线程作用域：回调线程可能残留无关任务，宁可记成未知也不记错归属
        LlmCallContext scope = call == null ? LlmCallContext.NONE : call.context();
        log.setScopeType(scope.type().getValue());
        log.setTaskId(scope.taskId());
        log.setRevisionId(scope.revisionId());
        log.setRoundNo(scope.roundNo());
        log.setStepId(scope.stepId());
        log.setSessionKey(scope.sessionKey());
        log.setRole(roleValue());
        log.setModel(request.modelName());
        log.setStatus(status.getValue());
        String requestJson = safeRequest(request);
        log.setRequestJson(requestJson);
        log.setRequestChars(requestJson.length());
        log.setRequestTime(call == null ? LocalDateTime.now() : call.requestTime());
        log.setCompleteTime(LocalDateTime.now());
        log.setDurationMs(call == null ? 0L
                : Math.max(0L, (System.nanoTime() - call.startedAtNanos()) / 1_000_000L));
        return log;
    }

    private String safeRequest(ChatRequest request) {
        try {
            return LlmCallPayloads.encodeRequest(request, redactor);
        } catch (RuntimeException e) {
            log.debug("llm call request encode failed, role={}, reason={}", roleValue(), e.getMessage());
            return "{}";
        }
    }

    private String safeToolCalls(List<ToolExecutionRequest> requests) {
        try {
            return LlmCallPayloads.encodeToolCalls(requests, redactor);
        } catch (RuntimeException e) {
            log.debug("llm call tool calls encode failed, role={}, reason={}", roleValue(), e.getMessage());
            return null;
        }
    }

    /**
     * 用量字段为空时保持 null，避免把供应商未上报记录成真实的 0。
     */
    private void applyUsage(LlmCallLog log, ModelUsage usage) {
        if (usage == null || usage.isEmpty()) {
            return;
        }
        log.setTokensInput(usage.inputTokens());
        log.setTokensOutput(usage.outputTokens());
        log.setTokensTotal(usage.totalTokens());
        log.setTokensCacheRead(usage.cacheReadTokens());
        log.setTokensCacheWrite(usage.cacheWriteTokens());
    }

    private PendingCall removePending(ChatRequest request) {
        try {
            return pending.remove(request);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 清理长期没有响应的调用，防止流式连接中断后请求对象被永久持有。
     *
     * 每次新请求都执行：条目数不多，代价是一次线性扫描；
     * 只在超过阈值时清理会让少量孤儿条目（含完整页面上下文）长期滞留。
     */
    private void evictStale() {
        LocalDateTime cutoff = LocalDateTime.now().minus(PENDING_TTL);
        synchronized (pending) {
            if (pending.isEmpty()) {
                return;
            }
            Iterator<Map.Entry<ChatRequest, PendingCall>> iterator = pending.entrySet().iterator();
            while (iterator.hasNext()) {
                if (iterator.next().getValue().requestTime().isBefore(cutoff)) {
                    iterator.remove();
                }
            }
            // TTL 清理后仍然过多，说明调用量异常或配对流中断；按请求时间丢弃最旧的，防止无限增长
            if (pending.size() > MAX_PENDING_CALLS) {
                List<Map.Entry<ChatRequest, PendingCall>> entries = new ArrayList<>(pending.entrySet());
                entries.sort(Comparator.comparing(entry -> entry.getValue().requestTime()));
                int excess = pending.size() - MAX_PENDING_CALLS;
                for (int index = 0; index < excess; index++) {
                    pending.remove(entries.get(index).getKey());
                }
            }
        }
    }

    private String roleValue() {
        return role == null ? null : role.getValue();
    }

    private record PendingCall(LlmCallContext context, long startedAtNanos, LocalDateTime requestTime) {
    }
}
