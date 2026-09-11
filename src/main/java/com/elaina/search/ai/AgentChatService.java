package com.elaina.search.ai;

import java.util.List;

import com.elaina.search.ai.memory.DbChatMemoryStore;
import com.elaina.search.config.AiProperties;
import com.elaina.search.model.entity.ChatSession;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.TokenStream;
import dev.langchain4j.service.tool.HallucinatedToolNameStrategy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * Agent 会话服务：装配 SearchAgent（AiServices）、编排"记忆-对话-展示"链路
 * <p>SRP：本类只做编排；工具在 SearchTools，记忆存储在 DbChatMemoryStore。
 * AI 未启用时降级返回普通提示，绝不 5xx（可用性红线）。</p>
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

    /**
     * Agent 实例懒加载缓存（模型 Bean 可用时构建一次；AiServices 实例线程安全）
     */
    private volatile SearchAgent searchAgent;

    public AgentChatService(ObjectProvider<ChatModel> chatModelProvider,
                            ObjectProvider<StreamingChatModel> streamingModelProvider,
                            DbChatMemoryStore memoryStore,
                            AgentResultCache agentResultCache,
                            AiProperties aiProperties,
                            SearchTools searchTools,
                            SiteCapabilityTools siteCapabilityTools,
                            DiscoveryTools discoveryTools,
                            ScriptStudioTools scriptStudioTools) {
        this.chatModelProvider = chatModelProvider;
        this.streamingModelProvider = streamingModelProvider;
        this.memoryStore = memoryStore;
        this.agentResultCache = agentResultCache;
        this.aiProperties = aiProperties;
        this.searchTools = searchTools;
        this.siteCapabilityTools = siteCapabilityTools;
        this.discoveryTools = discoveryTools;
        this.scriptStudioTools = scriptStudioTools;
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
                searchAgent = AiServices.builder(SearchAgent.class)
                        .chatModel(model)
                        .streamingChatModel(streamingModel)
                        .chatMemoryProvider(memoryId -> MessageWindowChatMemory.builder()
                                .id(memoryId)
                                .maxMessages(aiProperties.getMemoryWindow())
                                .chatMemoryStore(memoryStore)
                                .build())
                        .hallucinatedToolNameStrategy(toolExecutionRequest -> {
                            String retryMessage = String.format(
                                    "Tool '%s' does not exist. Available tools are: %s. " +
                                            "Please use one of the available tools.",
                                    toolExecutionRequest.name(), "listCapabilities,executeSearchPlan");
                            return ToolExecutionResultMessage.from(toolExecutionRequest, retryMessage);
                        })
                        .tools(searchTools, siteCapabilityTools, discoveryTools, scriptStudioTools)
                        .build();
                log.info("SearchAgent assembled, model={}", aiProperties.getModel());
            }
            return searchAgent;
        }
    }
}
