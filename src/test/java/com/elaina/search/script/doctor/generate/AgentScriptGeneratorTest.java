package com.elaina.search.script.doctor.generate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;

import com.elaina.search.ai.llm.LlmProvider;
import com.elaina.search.ai.llm.LlmProviderRegistry;
import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.ai.runtime.loop.AgentLoop;
import com.elaina.search.ai.runtime.loop.AgentLoopRequest;
import com.elaina.search.ai.runtime.loop.AgentLoopResult;
import com.elaina.search.ai.runtime.loop.AgentStopReason;
import com.elaina.search.ai.runtime.spill.SpillStore;
import com.elaina.search.ai.runtime.usage.ModelUsage;
import com.elaina.search.ai.runtime.usage.TaskTokenBudget;
import com.elaina.search.ai.runtime.usage.TaskTokenBudgetRegistry;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.script.ScriptDevLimits;
import com.elaina.search.config.script.ScriptExecutionLimits;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.enums.ScriptDevKindEnum;
import com.elaina.search.script.doctor.profile.SiteProfile;
import com.elaina.search.script.doctor.profile.SiteProfiler;
import com.elaina.search.script.doctor.profile.SiteProfilingResult;
import com.elaina.search.script.fetch.FetchStatusException;
import com.elaina.search.script.fetch.FetchStrategy;
import com.elaina.search.script.skill.SkillProvider;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.output.FinishReason;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 生成器行为测试：源站不可用时提前终止，修复轮走差分编辑并在应用失败后回退整篇重写。
 *
 * @author elaina
 */
class AgentScriptGeneratorTest {

    /**
     * 修复底稿：分页偏移直接用了页码
     */
    private static final String PREVIOUS_SCRIPT = """
            function search(keyword, page, opts) {
              var offset = page;
              return { items: [] };
            }
            """;

    private static final String EDIT_BLOCK = """
            <<<<<<< SEARCH
            var offset = page;
            =======
            var offset = (page - 1) * opts.filters.pageSize;
            >>>>>>> REPLACE
            """;

    @Test
    @DisplayName("探查全部失败于源站级错误时直接失败，不调用生成模型")
    void should_abort_before_generation_when_source_blocked() {
        FetchStrategy fetchStrategy = mock(FetchStrategy.class);
        when(fetchStrategy.fetch(any(), any())).thenThrow(new FetchStatusException(403));
        ScriptExecutionLimits execLimits =
                ScriptExecutionLimits.DEFAULT.withEgressMaxPerHostPerSecond(100);
        ScriptDevLimits devLimits = ScriptDevLimits.DEFAULT;
        ScriptSandbox sandbox = new ScriptSandbox(fetchStrategy, null, execLimits, devLimits);

        SiteProfiler profiler = mock(SiteProfiler.class);
        when(profiler.profile(any(), any())).thenAnswer(invocation -> {
            // 模拟探查工具在生成器会话内抓页面，失败结果应被统计到当前会话
            sandbox.siteProbe(9L).fetchPage("https://example.com/");
            return new SiteProfilingResult(emptyProfile(), ModelUsage.EMPTY, 1);
        });
        LlmProviderRegistry registry = mock(LlmProviderRegistry.class);
        when(registry.available(LlmRole.DOCTOR)).thenReturn(true);
        TaskTokenBudgetRegistry budgetRegistry = mock(TaskTokenBudgetRegistry.class);
        when(budgetRegistry.current(9L)).thenReturn(new TaskTokenBudget(1_000));
        AgentLoop agentLoop = mock(AgentLoop.class);

        AgentScriptGenerator generator = new AgentScriptGenerator(registry, devLimits, sandbox,
                agentLoop, budgetRegistry, mock(SpillStore.class), profiler,
                mock(SkillProvider.class));

        BusinessException error = assertThrows(BusinessException.class, () -> generator.generate(
                new ScriptGenerationRequest("demo", ScriptDevKindEnum.NEW, "https://example.com",
                        "搜索插画", null, List.of(), 9L)));

        assertEquals(ErrorCode.OPERATION_ERROR.getCode(), error.getCode());
        assertTrue(error.getMessage().contains("源站暂时不可用"));
        verifyNoInteractions(agentLoop);
    }

    @Test
    @DisplayName("修复轮把编辑块应用到上一版脚本，不重写整篇")
    void should_apply_diff_edit_on_repair_round() {
        AgentLoop agentLoop = mock(AgentLoop.class);
        when(agentLoop.run(any())).thenReturn(loopResult(EDIT_BLOCK));
        AgentScriptGenerator generator = newGenerator(ScriptDevLimits.DEFAULT, agentLoop);

        GeneratedScript generated = generator.generate(repairRequest());

        assertTrue(generated.content().contains("(page - 1) * opts.filters.pageSize"),
                generated.content());
        verify(agentLoop, times(1)).run(any());
        AgentLoopRequest request = captureRequests(agentLoop).get(0);
        assertTrue(systemText(request).contains("<<<<<<< SEARCH"), systemText(request));
        assertTrue(userText(request).contains("请按输出要求提交编辑块"), userText(request));
    }

    @Test
    @DisplayName("编辑块无法应用时在同一轮内回退整篇重写，用量累加")
    void should_fall_back_to_full_rewrite_when_edit_cannot_apply() {
        AgentLoop agentLoop = mock(AgentLoop.class);
        when(agentLoop.run(any())).thenReturn(
                loopResult(EDIT_BLOCK.replace("var offset = page;", "var offsetOfPage = page;")),
                loopResult("function search(keyword, page, opts) {\n  return { items: [] };\n}"));
        AgentScriptGenerator generator = newGenerator(ScriptDevLimits.DEFAULT, agentLoop);

        GeneratedScript generated = generator.generate(repairRequest());

        assertTrue(generated.content().startsWith("function search(keyword, page, opts)"),
                generated.content());
        assertTrue(generated.content().contains("return { items: [] };"), generated.content());
        List<AgentLoopRequest> requests = captureRequests(agentLoop);
        assertEquals(2, requests.size());
        assertFalse(systemText(requests.get(1)).contains("<<<<<<< SEARCH"));
        assertTrue(userText(requests.get(1)).contains("没有成功应用"), userText(requests.get(1)));
    }

    @Test
    @DisplayName("模型无视编辑要求直接给出整篇脚本时直接采用，不再发起重写")
    void should_accept_full_script_when_model_ignores_edit_format() {
        String fullScript = """
                /* atsume-script
                {"name":"demo","searchType":"illustration","allowedHosts":["example.com"]}
                */
                function search(keyword, page, opts) {
                  return { items: [] };
                }
                """;
        AgentLoop agentLoop = mock(AgentLoop.class);
        when(agentLoop.run(any())).thenReturn(loopResult(fullScript));
        AgentScriptGenerator generator = newGenerator(ScriptDevLimits.DEFAULT, agentLoop);

        GeneratedScript generated = generator.generate(repairRequest());

        assertTrue(generated.content().contains("function search(keyword, page, opts)"),
                generated.content());
        verify(agentLoop, times(1)).run(any());
    }

    @Test
    @DisplayName("关闭差分编辑后修复轮直接整篇重写")
    void should_rewrite_full_script_when_diff_edit_disabled() {
        ScriptDevLimits devLimits = ScriptDevLimits.DEFAULT.withDiffEditEnabled(false);
        AgentLoop agentLoop = mock(AgentLoop.class);
        when(agentLoop.run(any())).thenReturn(
                loopResult("function search(keyword, page, opts) {\n  return { items: [] };\n}"));
        AgentScriptGenerator generator = newGenerator(devLimits, agentLoop);

        GeneratedScript generated = generator.generate(repairRequest());

        assertTrue(generated.content().contains("return { items: [] };"));
        verify(agentLoop, times(1)).run(any());
        assertTrue(userText(captureRequests(agentLoop).get(0)).contains("请直接输出完整脚本"));
    }

    @Test
    @DisplayName("编辑输出被长度截断时不做部分应用，直接回退整篇重写")
    void should_fall_back_when_edit_output_truncated() {
        AgentLoop agentLoop = mock(AgentLoop.class);
        when(agentLoop.run(any())).thenReturn(
                truncated(EDIT_BLOCK),
                loopResult("/* atsume-script */\nfunction search(keyword, page, opts) {\n  return { items: [] };\n}"));
        AgentScriptGenerator generator = newGenerator(ScriptDevLimits.DEFAULT, agentLoop);

        GeneratedScript generated = generator.generate(repairRequest());

        assertTrue(generated.content().contains("return { items: [] }"), generated.content());
        List<AgentLoopRequest> requests = captureRequests(agentLoop);
        assertEquals(2, requests.size());
        assertTrue(userText(requests.get(1)).contains("被截断"), userText(requests.get(1)));
    }

    @Test
    @DisplayName("编辑块没有产生任何改动时按失败回退，不静默接受旧脚本")
    void should_fall_back_when_edit_block_changes_nothing() {
        AgentLoop agentLoop = mock(AgentLoop.class);
        when(agentLoop.run(any())).thenReturn(
                loopResult(EDIT_BLOCK.replace(
                        "var offset = (page - 1) * opts.filters.pageSize;", "var offset = page;")),
                loopResult("function search(keyword, page, opts) {\n  return { items: [] };\n}"));
        AgentScriptGenerator generator = newGenerator(ScriptDevLimits.DEFAULT, agentLoop);

        generator.generate(repairRequest());

        List<AgentLoopRequest> requests = captureRequests(agentLoop);
        assertEquals(2, requests.size());
        assertTrue(userText(requests.get(1)).contains("没有产生任何改动"),
                userText(requests.get(1)));
    }

    @Test
    @DisplayName("锚点命中多处时拒绝应用并回退整篇重写")
    void should_fall_back_when_anchor_is_ambiguous() {
        String duplicated = """
                function search(keyword, page, opts) {
                  if (page > 1) {
                    return null;
                  }
                  return null;
                }
                """;
        String block = """
                <<<<<<< SEARCH
                  return null;
                =======
                  return { items: [] };
                >>>>>>> REPLACE
                """;
        AgentLoop agentLoop = mock(AgentLoop.class);
        when(agentLoop.run(any())).thenReturn(loopResult(block),
                loopResult("function search(keyword, page, opts) {\n  return { items: [] };\n}"));
        AgentScriptGenerator generator = newGenerator(ScriptDevLimits.DEFAULT, agentLoop);

        generator.generate(repairRequest(duplicated));

        List<AgentLoopRequest> requests = captureRequests(agentLoop);
        assertEquals(2, requests.size());
        assertTrue(userText(requests.get(1)).contains("出现 2 次"), userText(requests.get(1)));
    }

    @Test
    @DisplayName("失败反馈按单条与合计上限截断，避免整段日志塞回模型")
    void should_limit_feedback_length() {
        AgentLoop agentLoop = mock(AgentLoop.class);
        when(agentLoop.run(any())).thenReturn(loopResult(EDIT_BLOCK));
        AgentScriptGenerator generator = newGenerator(ScriptDevLimits.DEFAULT, agentLoop);
        List<String> feedback = java.util.stream.IntStream.range(0, 5)
                .mapToObj(index -> "反馈" + index + "：" + "x".repeat(900))
                .toList();

        generator.generate(new ScriptGenerationRequest("demo", ScriptDevKindEnum.NEW,
                "https://example.com", "搜索插画", PREVIOUS_SCRIPT, feedback, 9L, emptyProfile()));

        String instruction = userText(captureRequests(agentLoop).get(0));
        assertTrue(instruction.contains("其余反馈已省略"), instruction);
        assertFalse(instruction.contains("x".repeat(901)), "单条反馈应被截断");
    }

    private AgentScriptGenerator newGenerator(ScriptDevLimits devLimits, AgentLoop agentLoop) {
        LlmProviderRegistry registry = mock(LlmProviderRegistry.class);
        when(registry.available(LlmRole.DOCTOR)).thenReturn(true);
        when(registry.getChatModel(LlmRole.DOCTOR)).thenReturn(mock(ChatModel.class));
        LlmProvider provider = mock(LlmProvider.class);
        when(provider.modelName()).thenReturn("doctor-model");
        when(registry.get(LlmRole.DOCTOR)).thenReturn(provider);
        TaskTokenBudgetRegistry budgetRegistry = mock(TaskTokenBudgetRegistry.class);
        when(budgetRegistry.current(9L)).thenReturn(new TaskTokenBudget(100_000));
        return new AgentScriptGenerator(registry, devLimits, mock(ScriptSandbox.class),
                agentLoop, budgetRegistry, mock(SpillStore.class), mock(SiteProfiler.class),
                mock(SkillProvider.class));
    }

    /**
     * 修复请求：带上一版脚本和失败反馈，画像已探查
     */
    private ScriptGenerationRequest repairRequest() {
        return repairRequest(PREVIOUS_SCRIPT);
    }

    private ScriptGenerationRequest repairRequest(String previousContent) {
        return new ScriptGenerationRequest("demo", ScriptDevKindEnum.NEW, "https://example.com",
                "搜索插画", previousContent,
                List.of("分页第 2 页与第 1 页重复：offset 直接使用了 page"), 9L, emptyProfile());
    }

    private AgentLoopResult loopResult(String content) {
        return new AgentLoopResult(content, new ModelUsage(100, 20, 120, 10, 0), 1, 0,
                AgentStopReason.COMPLETED, FinishReason.STOP);
    }

    private AgentLoopResult truncated(String content) {
        return new AgentLoopResult(content, new ModelUsage(100, 20, 120, 10, 0), 1, 0,
                AgentStopReason.COMPLETED, FinishReason.LENGTH);
    }

    private List<AgentLoopRequest> captureRequests(AgentLoop agentLoop) {
        ArgumentCaptor<AgentLoopRequest> captor = ArgumentCaptor.forClass(AgentLoopRequest.class);
        verify(agentLoop, atLeastOnce()).run(captor.capture());
        return captor.getAllValues();
    }

    private String systemText(AgentLoopRequest request) {
        return text(request.getInitialMessages().get(0));
    }

    private String userText(AgentLoopRequest request) {
        return text(request.getInitialMessages().get(1));
    }

    private String text(ChatMessage message) {
        return message instanceof UserMessage user ? user.singleText() : message.toString();
    }

    private SiteProfile emptyProfile() {
        return new SiteProfile("示例站", "https://example.com", SiteProfile.UNCONFIRMED,
                SiteProfile.UNCONFIRMED, SiteProfile.UNCONFIRMED, SiteProfile.UNCONFIRMED,
                SiteProfile.UNCONFIRMED, SiteProfile.UNCONFIRMED, SiteProfile.UNCONFIRMED,
                SiteProfile.UNCONFIRMED, SiteProfile.UNCONFIRMED, SiteProfile.UNCONFIRMED,
                SiteProfile.UNCONFIRMED);
    }
}
