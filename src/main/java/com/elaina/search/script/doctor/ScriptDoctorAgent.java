package com.elaina.search.script.doctor;

import com.elaina.search.ai.AgentPrompts;

import dev.langchain4j.service.Result;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/**
 * 脚本医生 Agent（A4.1 §9.6）：带工具的生成/修订 Agent
 * <p>工具由 {@link ScriptDoctorTools} 提供（fetchPage/readSkill/runSandboxTest 等），
 * 使模型"先看真实结构再写"，而非臆测接口；系统提示词由 {@link AgentPrompts} 分层组装。</p>
 *
 * @author elaina
 */
public interface ScriptDoctorAgent {

    @SystemMessage(AgentPrompts.SCRIPT_DOCTOR)
    Result<String> develop(@UserMessage String instruction);
}
