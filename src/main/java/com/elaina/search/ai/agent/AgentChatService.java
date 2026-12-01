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

import com.elaina.search.ai.llm.LlmProviderRegistry;
import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.ai.memory.DbChatMemoryStore;
import com.elaina.search.ai.memory.RoundWindowChatMemory;
import com.elaina.search.ai.runtime.context.CharRatioTokenEstimator;
import com.elaina.search.ai.runtime.context.compaction.LlmContextSummarizer;
import com.elaina.search.ai.runtime.context.compaction.SummarizingContextCompactor;
import com.elaina.search.ai.trace.LlmCallContext;
import com.elaina.search.ai.trace.LlmCallScope;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.ai.AiLimits;
import com.elaina.search.config.ai.AiProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.entity.ai.ChatSession;
import com.elaina.search.utils.text.JsonUtils;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.agent.tool.ToolSpecifications;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.TokenStream;
import dev.langchain4j.service.tool.AiServiceTool;
import dev.langchain4j.service.tool.ToolErrorHandlerResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Agent 会话服务：装配 SearchAgent（AiServices），把“工具-对话-展示”串成一条链路。
 * 模型统一从 {@link LlmProviderRegistry} 的 AGENT 角色解析，模型配置改完立即生效。
 *
 * @author elaina
 */
@Service
@Slf4j
public class AgentChatService {

    private final LlmProviderRegistry llmProviderRegistry;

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
     * 记录当前 Agent 实际使用的模型实例，模型配置变更后自动重建。
     */
    private volatile ChatModel agentChatModel;

    private volatile StreamingChatModel agentStreamingModel;

    private volatile ChatModel fallbackChatModel;

    /**
     * 全量工具清单，用于模型幻觉调用不存在的工具时给出可用列表。
     */
    private final String availableToolNames;

    public AgentChatService(LlmProviderRegistry llmProviderRegistry,
                            DbChatMemoryStore memoryStore,
                            AgentResultCache agentResultCache,
                            AiProperties aiProperties,
                            SearchTools searchTools,
                            SiteCapabilityTools siteCapabilityTools,
                            DiscoveryTools discoveryTools,
                            ScriptStudioTools scriptStudioTools,
                            SubAgentTools subAgentTools) {
        this.llmProviderRegistry = llmProviderRegistry;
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
     * AI 助手是否可用：AGENT 角色必须同时可用同步与流式模型。
     */
    public boolean isAiAvailable() {
        return llmProviderRegistry.available(LlmRole.AGENT)
                && llmProviderRegistry.getStreamingChatModel(LlmRole.AGENT) != null;
    }

    /**
     * 流式对话入口：检查模型并准备会话，返回可订阅的 TokenStream。
     */
    public TokenStream prepareAndStream(String sessionKey, String message) {
        ChatModel chatModel = llmProviderRegistry.getChatModel(LlmRole.AGENT);
        StreamingChatModel streamingModel = llmProviderRegistry.getStreamingChatModel(LlmRole.AGENT);
        if (chatModel == null || streamingModel == null) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR,
                    "AI 助手模型未配置，请先在“模型配置”里启用 agent 角色");
        }
        SearchAgent agent = obtainAgent(chatModel, streamingModel);
        ChatSession session = memoryStore.ensureSession(sessionKey);
        memoryStore.fillTitleIfAbsent(session, message);
        // 用户展示消息先落库，AI 消息在流结束时写入。
        memoryStore.appendDisplayMessage(sessionKey, UserMessage.from(message));
        // 同步触发流式请求时带上会话作用域；后续回调线程由模型客户端调度，只记录调用本身
        try (LlmCallScope.Handle ignored = LlmCallScope.open(LlmCallContext.chat(sessionKey))) {
            return agent.chatStream(sessionKey, message);
        }
    }

    /**
     * 同步对话入口，供非流式接口使用。
     */
    public AgentChatResponse chat(String sessionKey, String message) {
        ChatModel chatModel = llmProviderRegistry.getChatModel(LlmRole.AGENT);
        if (chatModel == null) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR,
                    "AI 助手模型未配置，请先在“模型配置”里启用 agent 角色");
        }
        StreamingChatModel streamingModel = llmProviderRegistry.getStreamingChatModel(LlmRole.AGENT);
        SearchAgent agent = obtainAgent(chatModel, streamingModel);
        ChatSession session = memoryStore.ensureSession(sessionKey);
        memoryStore.fillTitleIfAbsent(session, message);
        memoryStore.appendDisplayMessage(sessionKey, UserMessage.from(message));
        try {
            try (LlmCallScope.Handle ignored = LlmCallScope.open(LlmCallContext.chat(sessionKey))) {
                String reply = agent.chat(sessionKey, message);
                List<AgentChatResponse.ResultBlock> blocks = drainBlocks(sessionKey);
                persistAiDisplay(sessionKey, reply, JsonUtils.toJson(blocks));
                return new AgentChatResponse("ai", reply == null ? "" : reply, blocks);
            }
        } catch (RuntimeException e) {
            cleanupOnError(sessionKey);
            log.warn("agent sync chat failed, sessionKey={}, reason={}", sessionKey, e.getMessage());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "AI 对话失败，请稍后重试");
        }
    }

    /**
     * 取走本轮工具产生的结构化结果块。
     */
    public List<AgentChatResponse.ResultBlock> drainBlocks(String sessionKey) {
        List<AgentChatResponse.ResultBlock> blocks = agentResultCache.drain(sessionKey);
        agentResultCache.putLatest(sessionKey, blocks);
        return blocks;
    }

    public void persistAiDisplay(String sessionKey, String replyText, String blocksJson) {
        memoryStore.appendAiDisplayMessage(sessionKey, replyText, blocksJson);
    }

    /**
     * 异常场景清理，避免残留的展示块污染下一轮对话。
     */
    public void cleanupOnError(String sessionKey) {
        agentResultCache.drain(sessionKey);
    }

    /**
     * Agent 实例化：模型实例变化时重建，保证配置改完立即生效。
     */
    private SearchAgent obtainAgent(ChatModel chatModel, StreamingChatModel streamingModel) {
        SearchAgent agent = searchAgent;
        if (agent != null && chatModel == agentChatModel && streamingModel == agentStreamingModel) {
            return agent;
        }
        synchronized (this) {
            if (searchAgent == null || chatModel != agentChatModel
                    || streamingModel != agentStreamingModel) {
                AiServices<SearchAgent> builder = AiServices.builder(SearchAgent.class)
                        .chatModel(chatModel)
                        .chatMemoryProvider(memoryId -> newChatMemory(memoryId))
                        .maxToolCallingRoundTrips(Math.max(AiLimits.MAX_TOOL_CALLS, 1))
                        .hallucinatedToolNameStrategy(toolExecutionRequest -> dev.langchain4j.data.message.ToolExecutionResultMessage.from(
                                toolExecutionRequest,
                                "工具 '" + toolExecutionRequest.name() + "' 不存在。可用工具：" + availableToolNames
                                        + "。请使用正确工具之一。"))
                        .toolArgumentsErrorHandler((error, context) -> ToolErrorHandlerResult.text(
                                "工具参数解析失败：" + safeMessage(error) + "。请使用合法 JSON 重新调用该工具。"))
                        .toolExecutionErrorHandler((error, context) -> ToolErrorHandlerResult.text(
                                "工具执行失败：" + safeMessage(error) + "。请调整参数或换一种方式。"))
                        .registerListener(new AgentTraceListeners.Started())
                        .registerListener(new AgentTraceListeners.Completed())
                        .beforeToolExecution(exec -> log.info("agent tool start, invocationId={}, tool={}",
                                exec.invocationContext().invocationId(), exec.request().name()))
                        .afterToolExecution(exec -> log.info("agent tool done, invocationId={}, tool={}, resultLen={}",
                                exec.invocationContext().invocationId(), exec.request().name(),
                                exec.result() == null ? 0 : exec.result().length()));
                if (streamingModel != null) {
                    builder.streamingChatModel(streamingModel);
                }
                List<AiServiceTool> guardedTools = ToolGuards.withNoProgressGuard(
                        List.of(searchTools, siteCapabilityTools, discoveryTools, scriptStudioTools, subAgentTools));
                if (guardedTools != null) {
                    builder.tools(guardedTools);
                } else {
                    builder.tools(searchTools, siteCapabilityTools, discoveryTools, scriptStudioTools, subAgentTools);
                }
                searchAgent = builder.build();
                agentChatModel = chatModel;
                agentStreamingModel = streamingModel;
                log.info("SearchAgent assembled, model={}, tools=[{}]", aiProperties.getModel(), availableToolNames);
            }
            return searchAgent;
        }
    }

    /**
     * 空回复兜底：当工具链路未产生任何文本时，用无工具 Agent 做一次纯文本总结。
     */
    public String generateFallbackReply(String sessionKey, String userMessage) {
        try {
            SearchAgentFallback fallback = obtainFallbackAgent();
            try (LlmCallScope.Handle ignored = LlmCallScope.open(LlmCallContext.chat(sessionKey))) {
                String text = fallback.reply(sessionKey, "请根据这次对话直接回答用户：" + userMessage);
                return text == null ? "" : text.strip();
            }
        } catch (RuntimeException e) {
            log.warn("agent fallback reply failed, sessionKey={}, reason={}", sessionKey, e.getMessage());
            return "";
        }
    }

    private SearchAgentFallback obtainFallbackAgent() {
        ChatModel chatModel = llmProviderRegistry.getChatModel(LlmRole.AGENT);
        if (chatModel == null) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "AI 助手模型未配置");
        }
        SearchAgentFallback agent = fallbackAgent;
        if (agent != null && chatModel == fallbackChatModel) {
            return agent;
        }
        synchronized (this) {
            if (fallbackAgent == null || chatModel != fallbackChatModel) {
                fallbackAgent = AiServices.builder(SearchAgentFallback.class)
                        .chatModel(chatModel)
                        .chatMemoryProvider(memoryId -> newChatMemory(memoryId))
                        .build();
                fallbackChatModel = chatModel;
            }
            return fallbackAgent;
        }
    }

    /**
     * 会话记忆：超过轮次或 token 预算时把较早对话压成摘要，而不是直接丢弃。
     * 摘要模型复用 AGENT 角色，配置热更新后自动生效。
     */
    private RoundWindowChatMemory newChatMemory(Object memoryId) {
        return new RoundWindowChatMemory(memoryId, memoryStore,
                AiLimits.CONTEXT_MAX_TURNS, AiLimits.CONTEXT_MAX_TOKENS,
                new SummarizingContextCompactor(
                        new LlmContextSummarizer(llmProviderRegistry, LlmRole.AGENT),
                        new CharRatioTokenEstimator()));
    }

    private String safeMessage(Throwable error) {
        String message = error == null ? null : error.getMessage();
        return message == null ? "未知错误" : (message.length() > 200 ? message.substring(0, 200) : message);
    }
}
