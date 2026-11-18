package com.elaina.search.ai.agent;
import com.elaina.search.ai.tools.DiscoveryTools;
import com.elaina.search.ai.tools.ScriptStudioTools;
import com.elaina.search.ai.tools.SearchTools;
import com.elaina.search.ai.tools.SiteCapabilityTools;
import com.elaina.search.ai.tools.SubAgentTools;
import com.elaina.search.ai.tools.ToolGuards;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import com.elaina.search.ai.memory.DbChatMemoryStore;
import com.elaina.search.ai.memory.RoundWindowChatMemory;
import com.elaina.search.config.ai.AiProperties;
import com.elaina.search.model.entity.ai.ChatSession;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.agent.tool.ToolSpecifications;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.TokenStream;
import dev.langchain4j.service.tool.AiServiceTool;
import dev.langchain4j.service.tool.ToolErrorHandlerResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * Agent 会话服务：装配 SearchAgent（AiServices）、编排"记忆-对话-展示"链路
 * 本类只做编排；工具在 SearchTools，记忆存储在 DbChatMemoryStore。
 *
 * @author elaina
 */
@Service
@Slf4j
public class AgentChatService {

    private final ObjectProvider<ChatModel> chatModelProvider;

    private final ObjectProvider<StreamingChatModel> streamingModelProvider;

    private final DbChatMemoryStore memoryStore;

    private final AgentResultCache agentResultCache;

    private final AiProperties aiProperties;

    private final SearchTools searchTools;

    private final SiteCapabilityTools siteCapabilityTools;

    private final DiscoveryTools discoveryTools;

    private final ScriptStudioTools scriptStudioTools;

    private final SubAgentTools subAgentTools;

    private volatile SearchAgent searchAgent;

    private volatile SearchAgentFallback fallbackAgent;

    /**
     * 全部可用工具名，用于纠正模型幻觉工具名
     */
    private final String availableToolNames;

    public AgentChatService(ObjectProvider<ChatModel> chatModelProvider,
                            ObjectProvider<StreamingChatModel> streamingModelProvider,
                            DbChatMemoryStore memoryStore,
                            AgentResultCache agentResultCache,
                            AiProperties aiProperties,
                            SearchTools searchTools,
                            SiteCapabilityTools siteCapabilityTools,
                            DiscoveryTools discoveryTools,
                            ScriptStudioTools scriptStudioTools,
                            SubAgentTools subAgentTools) {
        this.chatModelProvider = chatModelProvider;
        this.streamingModelProvider = streamingModelProvider;
        this.memoryStore = memoryStore;
        this.agentResultCache = agentResultCache;
        this.aiProperties = aiProperties;
        this.searchTools = searchTools;
        this.siteCapabilityTools = siteCapabilityTools;
        this.discoveryTools = discoveryTools;
        this.scriptStudioTools = scriptStudioTools;
        this.subAgentTools = subAgentTools;
        List<String> names = new ArrayList<>();
        for (Object tools : List.of(searchTools, siteCapabilityTools, discoveryTools, scriptStudioTools, subAgentTools)) {
            ToolSpecifications.toolSpecificationsFrom(tools).stream()
                    .map(ToolSpecification::name).forEach(names::add);
        }
        this.availableToolNames = names.stream().distinct().collect(Collectors.joining(", "));
    }

    /**
     * AI 是否可用（总开关 + 模型 Bean 存在）
     */
    public boolean isAiAvailable() {
        return aiProperties.isEnabled() && chatModelProvider.getIfAvailable() != null;
    }

    /**
     * 流式对话（/agent 主链路）：调用前完成记忆准备，返回 TokenStream 供控制器绑定 SSE 回调；
     * 完成回调中负责 AI 展示消息落库与结果块交付
     */
    public TokenStream prepareAndStream(String sessionKey, String message, Long userId) {
        StreamingChatModel model = streamingModelProvider.getIfAvailable();
        if (!aiProperties.isEnabled() || model == null) {
            // 正常流程控制器会先做 isAiAvailable 检查，此处仅作防御性兜底
            throw new IllegalStateException("AI disabled");
        }
        SearchAgent agent = obtainAgent();
        ChatSession session = memoryStore.ensureSession(sessionKey, userId);
        memoryStore.fillTitleIfAbsent(session, message);
        // 用户展示消息入审计（AI 侧消息在 onCompleteResponse 回调中落库）
        memoryStore.appendDisplayMessage(sessionKey, UserMessage.from(message));

        // 工具内的会话上下文由 @MemoryId 注入（异步线程安全）
        return agent.chatStream(sessionKey, message);
    }

    /**
     * 流式完成收尾（控制器在 onCompleteResponse 中调用）：
     * 1) 结果块出栈交给控制器序列化；2) AI 全文 + 结果块 JSON 落库（刷新后仍可渲染）
     */
    public List<AgentChatResponse.ResultBlock> drainBlocks(String sessionKey) {
        List<AgentChatResponse.ResultBlock> blocks = agentResultCache.drain(sessionKey);
        // 非破坏性副本：站内能力工具（收藏第 N 条）跨轮读取最近结果
        agentResultCache.putLatest(sessionKey, blocks);
        return blocks;
    }

    public void persistAiDisplay(String sessionKey, String replyText, String blocksJson) {
        memoryStore.appendAiDisplayMessage(sessionKey, replyText, blocksJson);
    }

    /**
     * 异常清场（丢弃本轮半成品结果块）
     */
    public void cleanupOnError(String sessionKey) {
        agentResultCache.drain(sessionKey);
    }

    /**
     * Agent 实例懒构建（仅构建一次；同步/流式模型同时注册）
     */
    private SearchAgent obtainAgent() {
        SearchAgent agent = searchAgent;
        if (agent != null) {
            return agent;
        }
        synchronized (this) {
            if (searchAgent == null) {
                ChatModel model = chatModelProvider.getObject();
                StreamingChatModel streamingModel = streamingModelProvider.getObject();
                AiServices<SearchAgent> builder = AiServices.builder(SearchAgent.class)
                        .chatModel(model)
                        .streamingChatModel(streamingModel)
                        .chatMemoryProvider(memoryId -> new RoundWindowChatMemory(memoryId, memoryStore,
                                aiProperties.getContextMaxTurns(), aiProperties.getContextMaxTokens()))
                        // 工具轮次上限：默认 100 过高，模型工具失败时会反复空转
                        .maxToolCallingRoundTrips(Math.max(aiProperties.getMaxToolCalls(), 1))
                        // 幻觉工具名：回灌真实可用工具清单，让模型自纠而非抛异常
                        .hallucinatedToolNameStrategy(toolExecutionRequest -> ToolExecutionResultMessage.from(
                                toolExecutionRequest,
                                "工具 '" + toolExecutionRequest.name() + "' 不存在。可用工具：" + availableToolNames
                                        + "。请使用上述工具之一。"))
                        // 工具参数 JSON 非法：回灌提示，避免整条流因解析异常中断
                        .toolArgumentsErrorHandler((error, context) -> ToolErrorHandlerResult.text(
                                "工具参数解析失败（" + safeMessage(error) + "）。请用合法 JSON 重新调用该工具。"))
                        // 工具执行异常：回灌提示，让模型换策略而非重复同一调用
                        .toolExecutionErrorHandler((error, context) -> ToolErrorHandlerResult.text(
                                "工具执行失败（" + safeMessage(error) + "）。请调整参数或换用其他方式。"))
                        // 可观测性：每轮起止 + 工具调用都带 invocationId，便于关联诊断
                        .registerListener(new AgentTraceListeners.Started())
                        .registerListener(new AgentTraceListeners.Completed())
                        .beforeToolExecution(exec -> log.info("agent tool start, invocationId={}, tool={}",
                                exec.invocationContext().invocationId(), exec.request().name()))
                        .afterToolExecution(exec -> log.info("agent tool done, invocationId={}, tool={}, resultLen={}",
                                exec.invocationContext().invocationId(), exec.request().name(),
                                exec.result() == null ? 0 : exec.result().length()));
                // 无进展保护：同一轮内相同 (工具, 参数) 重复调用超过阈值即回灌提示，阻止空转
                List<AiServiceTool> guardedTools = ToolGuards.withNoProgressGuard(
                        List.of(searchTools, siteCapabilityTools, discoveryTools, scriptStudioTools, subAgentTools));
                if (guardedTools != null) {
                    builder.tools(guardedTools);
                } else {
                    builder.tools(searchTools, siteCapabilityTools, discoveryTools, scriptStudioTools, subAgentTools);
                }
                searchAgent = builder.build();
                log.info("SearchAgent assembled, model={}, tools=[{}]", aiProperties.getModel(), availableToolNames);
            }
            return searchAgent;
        }
    }

    /**
     * 空回复兜底：主链路未产出任何文本时，用无工具 Agent 基于已获得的工具结果强制收尾。
     * 失败返回空串，由调用方再兜底为通用提示。
     */
    public String generateFallbackReply(String sessionKey, String userMessage) {
        try {
            SearchAgentFallback fallback = obtainFallbackAgent();
            String text = fallback.reply(sessionKey, "请基于已有信息用简短中文直接回答：" + userMessage);
            return text == null ? "" : text.strip();
        } catch (RuntimeException e) {
            log.warn("agent fallback reply failed, sessionKey={}, reason={}", sessionKey, e.getMessage());
            return "";
        }
    }

    private SearchAgentFallback obtainFallbackAgent() {
        SearchAgentFallback agent = fallbackAgent;
        if (agent != null) {
            return agent;
        }
        synchronized (this) {
            if (fallbackAgent == null) {
                fallbackAgent = AiServices.builder(SearchAgentFallback.class)
                        .chatModel(chatModelProvider.getObject())
                        .chatMemoryProvider(memoryId -> new RoundWindowChatMemory(memoryId, memoryStore,
                                aiProperties.getContextMaxTurns(), aiProperties.getContextMaxTokens()))
                        .build();
            }
            return fallbackAgent;
        }
    }

    private String safeMessage(Throwable error) {
        String message = error == null ? null : error.getMessage();
        return message == null ? "未知错误" : (message.length() > 200 ? message.substring(0, 200) : message);
    }
}
