package com.elaina.search.ai.subagent;

import dev.langchain4j.service.Result;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/**
 * 脚本审查子 Agent：独立安全审核一段脚本，返回 JSON 文本（由调用方解析）。
 * <p>无工具、无主对话记忆，模型角色为 REVIEWER。</p>
 *
 * @author elaina
 */
public interface ScriptReviewSubAgent {

    @SystemMessage(SubAgentPrompts.SCRIPT_REVIEW)
    Result<String> review(@UserMessage String script);
}
