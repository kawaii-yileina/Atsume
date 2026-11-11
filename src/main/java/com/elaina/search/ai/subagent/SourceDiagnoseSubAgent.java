package com.elaina.search.ai.subagent;

import dev.langchain4j.service.Result;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/**
 * 脚本源诊断子 Agent：根据健康数据给出原因与处置建议。
 * <p>无工具、无主对话记忆，模型角色为 DOCTOR。</p>
 *
 * @author elaina
 */
public interface SourceDiagnoseSubAgent {

    @SystemMessage(SubAgentPrompts.SOURCE_DIAGNOSE)
    Result<String> diagnose(@UserMessage String healthData);
}
