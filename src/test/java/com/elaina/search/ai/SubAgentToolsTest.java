package com.elaina.search.ai;
import com.elaina.search.ai.tools.SubAgentTools;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.ai.subagent.ScriptReviewSubAgent;
import com.elaina.search.ai.subagent.SourceDiagnoseSubAgent;
import com.elaina.search.ai.subagent.SubAgentRunner;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.service.script.ScriptRevisionService;
import com.elaina.search.service.script.ScriptSourceService;

import dev.langchain4j.model.output.FinishReason;
import dev.langchain4j.service.Result;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 子 Agent 工具测试（方案 A）：审查走子 Agent，诊断有降级兜底
 *
 * @author elaina
 */
class SubAgentToolsTest {

    private SubAgentTools tools(SubAgentRunner runner, ScriptRegistry registry) {
        return new SubAgentTools(runner, registry, mock(ScriptSourceService.class),
                mock(ScriptRevisionService.class));
    }

    @Test
    @DisplayName("脚本审查：委托 REVIEWER 子 Agent 并解析结论")
    void should_review_via_sub_agent() {
        SubAgentRunner runner = mock(SubAgentRunner.class);
        when(runner.available(LlmRole.REVIEWER)).thenReturn(true);
        ScriptReviewSubAgent reviewAgent = mock(ScriptReviewSubAgent.class);
        when(reviewAgent.review(anyString())).thenReturn(
                new Result<>("{\"safe\": false, \"reasons\": [\"硬编码 Token\"]}", null, List.of(),
                        FinishReason.STOP, List.of()));
        when(runner.get(ScriptReviewSubAgent.class, LlmRole.REVIEWER)).thenReturn(reviewAgent);

        String result = tools(runner, mock(ScriptRegistry.class)).reviewScript("s", "function search(){}");

        assertTrue(result.contains("不安全"));
        assertTrue(result.contains("硬编码 Token"));
    }

    @Test
    @DisplayName("脚本源诊断：诊断模型不可用时降级返回健康数据")
    void should_fallback_when_diagnose_model_unavailable() {
        SubAgentRunner runner = mock(SubAgentRunner.class);
        when(runner.available(LlmRole.DOCTOR)).thenReturn(false);
        ScriptRegistry registry = mock(ScriptRegistry.class);
        ScriptMeta meta = new ScriptMeta();
        meta.setName("yandere");
        meta.setRequiresAuth(false);
        ScriptDefinition definition = mock(ScriptDefinition.class);
        when(definition.meta()).thenReturn(meta);
        when(registry.getDefinition("yandere")).thenReturn(definition);
        when(registry.failureCount("yandere")).thenReturn(5);

        String result = tools(runner, registry).diagnoseScriptSource("s", "yandere");

        assertTrue(result.contains("健康数据"));
        assertTrue(result.contains("连续失败次数=5"));
    }

    @Test
    @DisplayName("脚本源诊断：模型可用时返回子 Agent 诊断")
    void should_diagnose_via_sub_agent() {
        SubAgentRunner runner = mock(SubAgentRunner.class);
        when(runner.available(LlmRole.DOCTOR)).thenReturn(true);
        SourceDiagnoseSubAgent diagnoseAgent = mock(SourceDiagnoseSubAgent.class);
        when(diagnoseAgent.diagnose(anyString())).thenReturn(
                new Result<>("该源持续失败，建议改用其他源并等待修复。", null, List.of(),
                        FinishReason.STOP, List.of()));
        when(runner.get(SourceDiagnoseSubAgent.class, LlmRole.DOCTOR)).thenReturn(diagnoseAgent);
        ScriptRegistry registry = mock(ScriptRegistry.class);
        ScriptMeta meta = new ScriptMeta();
        meta.setName("pixiv");
        ScriptDefinition definition = mock(ScriptDefinition.class);
        when(definition.meta()).thenReturn(meta);
        when(registry.getDefinition("pixiv")).thenReturn(definition);

        String result = tools(runner, registry).diagnoseScriptSource("s", "pixiv");

        assertTrue(result.contains("建议改用其他源"));
    }
}
