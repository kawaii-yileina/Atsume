package com.elaina.search.ai.agent;
import com.elaina.search.ai.tools.SearchTools;

import dev.langchain4j.service.MemoryId;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.TokenStream;
import dev.langchain4j.service.UserMessage;

/**
 * 会话搜索智能体（LangChain4j AiServices 接口式声明）
 * 记忆由 ChatMemoryProvider 注入；工具调用由 SearchTools 等提供。
 * 系统提示词由 {@link AgentPrompts} 分层组装，chat 供非流式调用（预留），chatStream 为 /agent 页主链路（SSE 流式）。
 *
 * @author elaina
 */
public interface SearchAgent {

    /**
     * 一轮对话：Agent 自主决定调用哪些工具（列能力/执行搜索），组织中文回复
     *
     * @param sessionId 会话 id（记忆隔离键）
     * @param message   用户输入
     * @return 面向用户的回复文本
     */
    @SystemMessage(AgentPrompts.SEARCH_AGENT)
    String chat(@MemoryId String sessionId, @UserMessage String message);

    /**
     * 流式对话：TokenStream 逐段输出（onPartialResponse/onCompleteResponse/onError）
     */
    @SystemMessage(AgentPrompts.SEARCH_AGENT)
    TokenStream chatStream(@MemoryId String sessionId, @UserMessage String message);
}
