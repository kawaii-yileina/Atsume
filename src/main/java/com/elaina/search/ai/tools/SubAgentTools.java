package com.elaina.search.ai.tools;

import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.ai.subagent.ScriptReviewSubAgent;
import com.elaina.search.ai.subagent.SourceDiagnoseSubAgent;
import com.elaina.search.ai.subagent.SubAgentRunner;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.entity.script.ScriptSource;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.doctor.review.ReviewVerdict;
import com.elaina.search.script.doctor.review.ReviewVerdictParser;
import com.elaina.search.service.script.ScriptRevisionService;
import com.elaina.search.service.script.ScriptSourceService;
import com.elaina.search.utils.text.PromptSafety;

import org.apache.commons.lang3.StringUtils;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 子 Agent 工具集（方案 A）：把只读的子 Agent 能力暴露给主对话 Agent。
 * 当前开放：脚本审查（reviewScript）、脚本源诊断（diagnoseScriptSource）。
 * 子 Agent 无主对话记忆、按角色取模型，主 Agent 只拿到结构化/精简结论。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class SubAgentTools {

    private static final int SCRIPT_MAX_CHARS = 20000;

    private final SubAgentRunner subAgentRunner;

    private final ScriptRegistry scriptRegistry;

    private final ScriptSourceService scriptSourceService;

    private final ScriptRevisionService scriptRevisionService;

    @Tool("审查一段数据源脚本的安全性与规范性，返回结论与问题清单；用户贴出脚本或怀疑脚本不安全时使用")
    public String reviewScript(@ToolMemoryId String sessionId, @P("脚本全文") String scriptContent) {
        if (StringUtils.isBlank(scriptContent)) {
            return "请提供要审查的脚本内容";
        }
        if (!subAgentRunner.available(LlmRole.REVIEWER)) {
            return "审查模型不可用，暂时无法完成审查";
        }
        try {
            String raw = subAgentRunner.get(ScriptReviewSubAgent.class, LlmRole.REVIEWER)
                    .review(PromptSafety.wrapUntrusted("script",
                            StringUtils.abbreviate(scriptContent, SCRIPT_MAX_CHARS)))
                    .content();
            ReviewVerdict verdict = ReviewVerdictParser.parse(raw, "reviewer");
            StringBuilder report = new StringBuilder(verdict.safe() ? "审查结论：安全" : "审查结论：不安全");
            if (verdict.reasons() != null && !verdict.reasons().isEmpty()) {
                report.append("\n问题清单：");
                verdict.reasons().forEach(reason -> report.append("\n- ").append(reason));
            }
            return report.toString();
        } catch (RuntimeException e) {
            log.warn("reviewScript failed, sessionId={}, reason={}", sessionId, e.getMessage());
            return "审查失败：" + e.getMessage();
        }
    }

    @Tool("诊断脚本数据源为什么失败，返回原因与处置建议；listScriptSources 显示某源异常时调用")
    public String diagnoseScriptSource(@ToolMemoryId String sessionId,
                                       @P("脚本名，来自 listScriptSources") String scriptName) {
        String name = StringUtils.trimToEmpty(scriptName);
        ScriptDefinition definition = scriptRegistry.getDefinition(name);
        if (definition == null) {
            return "脚本不存在: " + scriptName + "（可用脚本见 listScriptSources）";
        }
        int failures = scriptRegistry.failureCount(name);
        ScriptSource source = scriptSourceService.getByName(name);
        ScriptRevision latest = null;
        if (source != null && source.getActiveRevisionId() != null) {
            latest = scriptRevisionService.getById(source.getActiveRevisionId());
        }
        String health = "脚本名=" + name
                + "，连续失败次数=" + failures
                + "，源状态=" + (source == null ? "未知" : source.getStatus())
                + "，需要登录凭据=" + definition.meta().isRequiresAuth()
                + "，最近测试=" + (latest == null ? "无" : StringUtils.defaultIfBlank(latest.getTestStatus(), "无"))
                + "，最近质量=" + (latest == null ? "无" : StringUtils.defaultIfBlank(latest.getQualityStatus(), "无"));

        if (!subAgentRunner.available(LlmRole.DOCTOR)) {
            return "脚本 " + name + " 健康数据：" + health + "（诊断模型不可用，以上为原始数据）";
        }
        try {
            String advice = subAgentRunner.get(SourceDiagnoseSubAgent.class, LlmRole.DOCTOR)
                    .diagnose(health).content();
            return "脚本源诊断（" + name + "）：\n" + StringUtils.defaultIfBlank(advice, "暂无诊断结果").strip();
        } catch (RuntimeException e) {
            log.warn("diagnoseScriptSource failed, sessionId={}, reason={}", sessionId, e.getMessage());
            return "脚本 " + name + " 健康数据：" + health + "（诊断失败：" + e.getMessage() + "）";
        }
    }
}
