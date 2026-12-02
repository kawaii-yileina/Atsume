package com.elaina.search.ai.subagent;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import com.elaina.search.ai.agent.AgentTraceListeners;
import com.elaina.search.ai.tools.ToolGuards;
import com.elaina.search.ai.llm.LlmProviderRegistry;
import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.ai.AiLimits;
import com.elaina.search.config.ai.AiProperties;
import com.elaina.search.exception.ThrowUtils;

import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.tool.AiServiceTool;
import dev.langchain4j.service.tool.ToolErrorHandlerResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 子 Agent 运行器：为职责单一的子 Agent 构建隔离的调用环境。
 * 与主对话 Agent 的区别：
 *   不共享主对话记忆（无 chatMemory），上下文干净；
 *   按角色取模型（可配不同模型，互不干扰）；
 *   统一的工具错误回灌、工具无进展保护、轮次上限与轨迹日志；
 *   按「接口 + 角色 + 模型」缓存，模型配置变更后自动重建。
 *
 *
 * @author elaina
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SubAgentRunner {

    private final LlmProviderRegistry llmProviderRegistry;

    private final AiProperties aiProperties;

    private final ConcurrentHashMap<String, Object> cache = new ConcurrentHashMap<>();

    /**
     * 角色是否可用（不可用时调用方应降级）
     */
    public boolean available(LlmRole role) {
        return llmProviderRegistry.available(role);
    }

    public <T> T get(Class<T> iface, LlmRole role) {
        return get(iface, role, List.of());
    }

    @SuppressWarnings("unchecked")
    public <T> T get(Class<T> iface, LlmRole role, List<Object> tools) {
        String modelName = llmProviderRegistry.get(role) == null
                ? "" : llmProviderRegistry.get(role).modelName();
        String key = iface.getName() + "::" + role.getValue() + "::" + modelName;
        return (T) cache.computeIfAbsent(key, ignored -> build(iface, role, tools));
    }

    private <T> Object build(Class<T> iface, LlmRole role, List<Object> tools) {
        ChatModel model = llmProviderRegistry.getChatModel(role);
        ThrowUtils.throwIf(model == null, ErrorCode.OPERATION_ERROR,
                "子 Agent 模型不可用: " + role.getValue());
        AiServices<T> builder = AiServices.builder(iface)
                .chatModel(model)
                .maxToolCallingRoundTrips(Math.max(AiLimits.MAX_TOOL_CALLS, 1))
                .hallucinatedToolNameStrategy(request -> ToolExecutionResultMessage.from(request,
                        "工具 '" + request.name() + "' 不存在。请使用已提供的工具，或直接给出结论。"))
                .toolArgumentsErrorHandler((error, context) -> ToolErrorHandlerResult.text(
                        "工具参数解析失败（" + safeMessage(error) + "）。请用合法参数重新调用。"))
                .toolExecutionErrorHandler((error, context) -> ToolErrorHandlerResult.text(
                        "工具执行失败（" + safeMessage(error) + "）。请换用其他方式。"))
                .registerListener(new AgentTraceListeners.Started())
                .registerListener(new AgentTraceListeners.Completed());
        if (tools != null && !tools.isEmpty()) {
            List<AiServiceTool> guarded = ToolGuards.withNoProgressGuard(tools);
            if (guarded != null) {
                builder.tools(guarded);
            } else {
                builder.tools(tools.toArray());
            }
        }
        T agent = builder.build();
        log.info("sub agent built, interface={}, role={}", iface.getSimpleName(), role.getValue());
        return agent;
    }

    private String safeMessage(Throwable error) {
        String message = error == null ? null : error.getMessage();
        return message == null ? "未知错误" : (message.length() > 200 ? message.substring(0, 200) : message);
    }
}
