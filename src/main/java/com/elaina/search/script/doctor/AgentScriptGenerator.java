package com.elaina.search.script.doctor;

import com.elaina.search.ai.llm.LlmProviderRegistry;
import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.enums.ScriptDevKindEnum;
import com.elaina.search.utils.ScriptContentExtractor;

import cn.hutool.core.util.StrUtil;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.service.AiServices;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 基于 LangChain4j AiServices 的脚本生成器（A4.1 §9.6）：带工具（侦察/自测）的生成 Agent
 * <p>懒构建 Agent；模型来自 {@link LlmProviderRegistry} 的 DOCTOR 角色。</p>
 *
 * @author elaina
 */
@Component
@Slf4j
public class AgentScriptGenerator implements ScriptGenerator {

    private final LlmProviderRegistry llmProviderRegistry;

    private final ScriptDoctorTools scriptDoctorTools;

    private volatile ScriptDoctorAgent agent;

    public AgentScriptGenerator(LlmProviderRegistry llmProviderRegistry, ScriptDoctorTools scriptDoctorTools) {
        this.llmProviderRegistry = llmProviderRegistry;
        this.scriptDoctorTools = scriptDoctorTools;
    }

    @Override
    public boolean available() {
        return llmProviderRegistry.available(LlmRole.DOCTOR);
    }

    @Override
    public GeneratedScript generate(ScriptGenerationRequest request) {
        ThrowUtils.throwIf(!available(), ErrorCode.OPERATION_ERROR, "脚本生成模型不可用（请检查 nexus.llm/nexus.ai 配置）");
        long start = System.currentTimeMillis();
        String raw = agent().develop(buildInstruction(request));
        String content = ScriptContentExtractor.extract(raw);
        ThrowUtils.throwIf(StrUtil.isBlank(content), ErrorCode.OPERATION_ERROR, "模型未产出脚本内容");
        return new GeneratedScript(content, llmProviderRegistry.get(LlmRole.DOCTOR).modelName(),
                System.currentTimeMillis() - start);
    }

    private ScriptDoctorAgent agent() {
        if (agent == null) {
            synchronized (this) {
                if (agent == null) {
                    ChatModel model = llmProviderRegistry.getChatModel(LlmRole.DOCTOR);
                    agent = AiServices.builder(ScriptDoctorAgent.class)
                            .chatModel(model)
                            .tools(scriptDoctorTools)
                            .build();
                }
            }
        }
        return agent;
    }

    /**
     * 组装生成指令：目标信息 + 上一轮脚本 + 失败反馈（强制逐条解决）
     */
    private String buildInstruction(ScriptGenerationRequest request) {
        StringBuilder builder = new StringBuilder();
        builder.append("目标脚本名: ").append(request.scriptName()).append("\n");
        builder.append("任务类型: ")
                .append(request.kind() == ScriptDevKindEnum.FIX ? "修复失效脚本" : "新建数据源").append("\n");
        builder.append("目标站点: ").append(StrUtil.blankToDefault(request.targetUrl(), "（未提供）")).append("\n");
        if (StrUtil.isNotBlank(request.requirement())) {
            builder.append("用户需求: ").append(request.requirement()).append("\n");
        }
        if (StrUtil.isNotBlank(request.previousContent())) {
            builder.append("\n上一轮脚本（请在此基础上修订）:\n```js\n")
                    .append(request.previousContent()).append("\n```\n");
        }
        if (request.feedback() != null && !request.feedback().isEmpty()) {
            builder.append("\n上一轮未通过原因（必须逐条解决）:\n");
            request.feedback().forEach(item -> builder.append("- ").append(item).append("\n"));
        }
        builder.append("\n请按工作方式执行，最终只输出完整脚本的 ```js 代码块。");
        return builder.toString();
    }
}
