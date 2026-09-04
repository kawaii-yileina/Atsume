package com.elaina.search.ai;

import java.util.List;

import com.elaina.search.ai.memory.DbChatMemoryStore;
import com.elaina.search.config.AiProperties;
import com.elaina.search.model.entity.ChatSession;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.service.AiServices;
import lombok.RequiredArgsConstructor;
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
@RequiredArgsConstructor
public class AgentChatService {

    private final ObjectProvider<ChatModel> chatModelProvider;

    private final DbChatMemoryStore memoryStore;

    private final AgentResultCache agentResultCache;

    private final AiProperties aiProperties;

    private final SearchTools searchTools;

    /**
     * Agent 实例懒加载缓存（模型 Bean 可用时构建一次；AiServices 实例线程安全）
     */
    private volatile SearchAgent searchAgent;

    /**
     * 单轮对话：记忆持久化 → Agent 推理（工具调用）→ 展示消息落库 → 组装结构化响应
     */
    public AgentChatResponse chat(String sessionKey, String message, Long userId) {
        ChatModel model = chatModelProvider.getIfAvailable();
        if (!aiProperties.isEnabled() || model == null) {
            return new AgentChatResponse("fallback",
                    "AI 智能体未启用（需要配置 nexus.ai.enabled=true 并配置模型 Key），"
                            + "请使用普通搜索，或联系管理员开启 AI 能力。",
                    List.of());
        }

        SearchAgent agent = obtainAgent();
        ChatSession session = memoryStore.ensureSession(sessionKey, userId);
        memoryStore.fillTitleIfAbsent(session, message);

        // 展示消息（用户侧）入审计
        memoryStore.appendDisplayMessage(sessionKey, UserMessage.from(message));

        // Agent 推理：工具产生的结构化结果经 AgentResultCache 暂存（会话通过 ThreadLocal 绑定）
        SearchTools.bindSession(sessionKey);
        String reply;
        try {
            reply = agent.chat(sessionKey, message);
        } finally {
            SearchTools.clearSession();
        }
        List<AgentChatResponse.ResultBlock> blocks = agentResultCache.drain(sessionKey);

        // 展示消息（AI 侧）入审计
        memoryStore.appendDisplayMessage(sessionKey, AiMessage.from(reply));

        return new AgentChatResponse("ai", reply, blocks);
    }

    /**
     * Agent 实例懒构建（仅构建一次）
     */
    private SearchAgent obtainAgent() {
        SearchAgent agent = searchAgent;
        if (agent != null) {
            return agent;
        }
        synchronized (this) {
            if (searchAgent == null) {
                ChatModel model = chatModelProvider.getObject();
                searchAgent = AiServices.builder(SearchAgent.class)
                        .chatModel(model)
                        .chatMemoryProvider(memoryId -> MessageWindowChatMemory.builder()
                                .id(memoryId)
                                .maxMessages(aiProperties.getMemoryWindow())
                                .chatMemoryStore(memoryStore)
                                .build())
                        .tools(searchTools)
                        .build();
                log.info("SearchAgent assembled, model={}", aiProperties.getModel());
            }
            return searchAgent;
        }
    }
}
