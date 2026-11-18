package com.elaina.search.ai.agent;

import dev.langchain4j.service.MemoryId;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/**
 * 空回复兜底智能体（无工具）：主链路流式结束但未产出任何文本时，
 * 基于会话记忆里已获得的工具执行结果，强制模型直接给出最终回答。
 * 不带任何工具，杜绝再次陷入工具循环；仅用于兜底，不改变正常链路
 *
 * @author elaina
 */
public interface SearchAgentFallback {

    @SystemMessage("""
            你是 NexusSearch 聚合搜索的智能体。请基于上下文中已经获得的工具执行结果，
            用简短中文直接回答用户的问题；不要再调用任何工具，不要输出原始 JSON，
            也不要解释"我调用了什么工具"。若上下文确实没有可用信息，请如实说明并建议用户换个问法。
            """)
    String reply(@MemoryId String sessionId, @UserMessage String instruction);
}
