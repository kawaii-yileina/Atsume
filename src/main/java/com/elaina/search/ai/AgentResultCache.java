package com.elaina.search.ai;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import org.springframework.stereotype.Component;

/**
 * Agent 结果缓存：工具执行的结构化结果暂存于会话维度，
 * 对话结束后由控制器取出组装响应（LLM 只看到精简 JSON，完整数据走内存传递，避免大 payload 进上下文）
 *
 * @author elaina
 */
@Component
public class AgentResultCache {

    private final Cache<String, List<AgentChatResponse.ResultBlock>> cache = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(30))
            .maximumSize(2000)
            .build();

    /**
     * 追加本轮结果块
     */
    public void append(String sessionId, AgentChatResponse.ResultBlock block) {
        cache.asMap().computeIfAbsent(sessionId, k -> new ArrayList<>()).add(block);
    }

    /**
     * 取出并清空本轮结果块
     */
    public List<AgentChatResponse.ResultBlock> drain(String sessionId) {
        List<AgentChatResponse.ResultBlock> blocks = cache.asMap().remove(sessionId);
        return blocks == null ? List.of() : blocks;
    }
}
