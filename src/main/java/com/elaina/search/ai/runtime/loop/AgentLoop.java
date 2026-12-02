package com.elaina.search.ai.runtime.loop;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.elaina.search.ai.runtime.context.compaction.CompactionRequest;
import com.elaina.search.ai.runtime.context.compaction.CompactedContext;
import com.elaina.search.ai.runtime.context.ToolResult;
import com.elaina.search.ai.runtime.context.ToolResultRequest;
import com.elaina.search.ai.runtime.usage.ModelUsage;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.FinishReason;
import org.apache.commons.lang3.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 可复用的 Agent 工具循环。
 *
 * 与直接把工具交给 AiServices 相比，这里把成本控制点显式放在循环里：
 * 每轮调用前压缩上下文、每次工具结果过统一策略、每轮记录真实用量、
 * 工具轮次用尽后关闭工具发收尾请求，而不是抛异常让整次尝试作废。
 *
 * 循环只依赖 {@link AgentLoopRequest}，聊天 Agent、脚本生成 Agent 都可以复用。
 *
 * @author elaina
 */
@Slf4j
@Component
public class AgentLoop {

    /**
     * 收尾请求最多尝试次数：第一次没给出文本时再明确要求一次，仍为空则判定无输出。
     */
    private static final int MAX_FINALIZE_CALLS = 2;

    /**
     * 空输出后的统一提醒；收尾和普通补全共用，避免两处文案漂移。
     */
    private static final String EMPTY_OUTPUT_RETRY = "上一次没有返回可用内容。请直接输出完整结果，不要再请求任何工具。";

    /**
     * 执行一次完整循环。
     */
    public AgentLoopResult run(AgentLoopRequest request) {
        if (request == null || request.getChatModel() == null
                || request.getInitialMessages() == null || request.getInitialMessages().isEmpty()) {
            throw new IllegalArgumentException("Agent 循环缺少模型或初始消息");
        }
        List<ChatMessage> messages = new ArrayList<>(request.getInitialMessages());
        Map<String, AgentTool> toolIndex = indexTools(request.getTools());
        List<ToolSpecification> specifications = request.getTools().stream()
                .map(AgentTool::specification)
                .toList();
        RunMetrics metrics = new RunMetrics();
        RepeatToolCallGuard repeatGuard = new RepeatToolCallGuard();
        int toolSteps = 0;

        // 没有工具时就是一次普通补全：不能走收尾分支，否则会平白多一次“工具轮次已用完”的请求
        if (specifications.isEmpty()) {
            return runWithoutTools(request, messages, metrics);
        }

        while (true) {
            messages = compact(request, messages, metrics);
            boolean toolsAllowed = toolSteps < Math.max(request.getMaxToolSteps(), 0)
                    && !specifications.isEmpty();
            // 工具轮次用尽：关闭工具，追加一次明确的收尾请求
            if (!toolsAllowed) {
                return finalize(request, messages, metrics);
            }

            ChatResponse response = callModel(request, messages, specifications, metrics);
            AiMessage aiMessage = response.aiMessage();
            if (aiMessage == null) {
                return finalize(request, messages, metrics);
            }
            if (!aiMessage.hasToolExecutionRequests()) {
                messages.add(aiMessage);
                if (StringUtils.isBlank(aiMessage.text())) {
                    return finalize(request, messages, metrics);
                }
                return result(aiMessage.text(), metrics, AgentStopReason.COMPLETED);
            }

            messages.add(aiMessage);
            for (ToolExecutionRequest toolRequest : aiMessage.toolExecutionRequests()) {
                metrics.toolCalls++;
                request.getListener().onToolCall(toolSteps + 1, toolRequest.name(), toolRequest.arguments());
                String rawResult = executeTool(toolIndex, toolRequest);
                String guardedResult = repeatGuard.observe(toolRequest.name(), toolRequest.arguments())
                        .map(advice -> rawResult + "\n\n" + advice)
                        .orElse(rawResult);
                ToolResult applied = applyToolResultPolicy(request, toolRequest.name(), guardedResult);
                request.getListener().onToolResult(toolSteps + 1, toolRequest.name(),
                        guardedResult.length(), applied.truncated());
                messages.add(ToolExecutionResultMessage.from(toolRequest, applied.content()));
            }
            toolSteps++;
        }
    }

    /**
     * 每轮模型调用前按 token 和轮次压缩上下文。
     */
    private List<ChatMessage> compact(AgentLoopRequest request, List<ChatMessage> messages,
                                      RunMetrics metrics) {
        if (request.getContextMaxTokens() <= 0 && request.getContextMaxTurns() <= 0) {
            return messages;
        }
        CompactedContext compacted = request.getCompactor().compact(new CompactionRequest(
                messages, request.getContextMaxTokens(), request.getContextMaxTurns(),
                request.getRetainRecentToolResults()));
        if (compacted.changed()) {
            request.getListener().onCompacted(compacted.beforeTokens(), compacted.afterTokens());
            log.debug("agent context compacted, before={}, after={}, modelCalls={}, usage={}",
                    compacted.beforeTokens(), compacted.afterTokens(), metrics.modelCalls,
                    compacted.usage());
        }
        // 摘要式压缩会产生一次额外模型调用，成本必须计入同一任务预算和本轮用量
        if (compacted.usage() != null && !compacted.usage().isEmpty()) {
            request.getBudget().consume(compacted.usage());
            metrics.modelCalls++;
            metrics.usage = metrics.usage.plus(compacted.usage());
            request.getListener().onModelCall(metrics.modelCalls, compacted.usage());
        }
        // 压缩器可能返回不可变列表，循环后续还要追加消息，这里统一转成可变副本
        return new ArrayList<>(compacted.messages());
    }

    /**
     * 关闭工具后的收尾：只发文本请求，不再提供任何工具声明。
     */
    private AgentLoopResult finalize(AgentLoopRequest request, List<ChatMessage> messages,
                                     RunMetrics metrics) {
        List<ChatMessage> finalMessages = new ArrayList<>(messages);
        finalMessages.add(UserMessage.from(request.getFinalizationInstruction()));
        for (int attempt = 0; attempt < MAX_FINALIZE_CALLS; attempt++) {
            ChatResponse response = callModel(request, finalMessages, List.of(), metrics);
            AiMessage aiMessage = response.aiMessage();
            if (aiMessage != null && !aiMessage.hasToolExecutionRequests()
                    && StringUtils.isNotBlank(aiMessage.text())) {
                return result(aiMessage.text(), metrics, AgentStopReason.FINALIZED);
            }
            finalMessages.add(UserMessage.from(EMPTY_OUTPUT_RETRY));
        }
        log.warn("agent finalize produced empty output, modelCalls={}", metrics.modelCalls);
        return result("", metrics, AgentStopReason.EMPTY_OUTPUT);
    }

    /**
     * 无工具的普通补全；输出为空时明确要求一次，仍为空才判定无输出。
     */
    private AgentLoopResult runWithoutTools(AgentLoopRequest request, List<ChatMessage> messages,
                                            RunMetrics metrics) {
        List<ChatMessage> working = new ArrayList<>(messages);
        for (int attempt = 0; attempt < MAX_FINALIZE_CALLS; attempt++) {
            ChatResponse response = callModel(request, working, List.of(), metrics);
            AiMessage aiMessage = response.aiMessage();
            if (aiMessage != null && StringUtils.isNotBlank(aiMessage.text())) {
                return result(aiMessage.text(), metrics, AgentStopReason.COMPLETED);
            }
            working.add(UserMessage.from(EMPTY_OUTPUT_RETRY));
        }
        log.warn("agent produced empty output without tools, modelCalls={}", metrics.modelCalls);
        return result("", metrics, AgentStopReason.EMPTY_OUTPUT);
    }

    /**
     * 调用模型并计入用量；预算超限会在这里抛出，阻止后续调用。
     */
    private ChatResponse callModel(AgentLoopRequest request, List<ChatMessage> messages,
                                   List<ToolSpecification> specifications, RunMetrics metrics) {
        ChatRequest.Builder builder = ChatRequest.builder().messages(messages);
        if (specifications != null && !specifications.isEmpty()) {
            builder.toolSpecifications(specifications);
        }
        ChatResponse response = request.getChatModel().chat(builder.build());
        if (response == null) {
            throw new IllegalStateException("模型返回空响应");
        }
        ModelUsage usage = ModelUsage.from(response.tokenUsage());
        metrics.modelCalls++;
        metrics.usage = metrics.usage.plus(usage);
        metrics.lastFinishReason = response.finishReason();
        request.getBudget().consume(usage);
        request.getListener().onModelCall(metrics.modelCalls, usage);
        return response;
    }

    /**
     * 执行工具；参数解析或执行异常都回灌给模型，不中断循环。
     */
    private String executeTool(Map<String, AgentTool> toolIndex, ToolExecutionRequest toolRequest) {
        AgentTool tool = toolIndex.get(toolRequest.name());
        if (tool == null) {
            return "工具 '" + toolRequest.name() + "' 不存在。可用工具：" + String.join(", ", toolIndex.keySet())
                    + "。请改用正确工具，或直接输出结果。";
        }
        try {
            String result = tool.executor().execute(toolRequest, null);
            return result == null ? "" : result;
        } catch (RuntimeException e) {
            log.warn("agent tool failed, tool={}, reason={}", toolRequest.name(), e.getMessage());
            return "工具执行失败（" + safeMessage(e) + "）。请调整参数或换一种方式，不要重复同样的调用。";
        }
    }

    /**
     * 工具结果统一经过上下文策略；策略自身失败时降级为原样返回，不能影响循环。
     */
    private ToolResult applyToolResultPolicy(AgentLoopRequest request, String toolName, String content) {
        try {
            ToolResult result = request.getToolResultPolicy().apply(
                    new ToolResultRequest(request.getSpillScope(), toolName, content));
            return result == null ? ToolResult.untouched(content) : result;
        } catch (RuntimeException e) {
            log.warn("tool result policy failed, tool={}, reason={}", toolName, e.getMessage());
            return ToolResult.untouched(content);
        }
    }

    private Map<String, AgentTool> indexTools(List<AgentTool> tools) {
        Map<String, AgentTool> index = new HashMap<>();
        if (tools != null) {
            for (AgentTool tool : tools) {
                index.put(tool.specification().name(), tool);
            }
        }
        return index;
    }

    private AgentLoopResult result(String content, RunMetrics metrics, AgentStopReason reason) {
        return new AgentLoopResult(content == null ? "" : content, metrics.usage,
                metrics.modelCalls, metrics.toolCalls, reason, metrics.lastFinishReason);
    }

    private String safeMessage(Throwable error) {
        return StringUtils.abbreviate(
                StringUtils.defaultIfBlank(error.getMessage(), error.getClass().getSimpleName()), 200);
    }

    /**
     * 单次循环的可变统计。
     */
    private static final class RunMetrics {

        private int modelCalls;

        private int toolCalls;

        private ModelUsage usage = ModelUsage.EMPTY;

        private FinishReason lastFinishReason;
    }
}
