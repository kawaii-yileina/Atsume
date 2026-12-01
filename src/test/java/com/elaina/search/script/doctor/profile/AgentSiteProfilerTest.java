package com.elaina.search.script.doctor.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.elaina.search.ai.llm.LlmProvider;
import com.elaina.search.ai.llm.LlmProviderRegistry;
import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.ai.runtime.context.ToolResult;
import com.elaina.search.ai.runtime.loop.AgentLoop;
import com.elaina.search.ai.runtime.loop.AgentLoopRequest;
import com.elaina.search.ai.runtime.loop.AgentLoopResult;
import com.elaina.search.ai.runtime.loop.AgentStopReason;
import com.elaina.search.ai.runtime.spill.SpillReadTool;
import com.elaina.search.ai.runtime.usage.ModelUsage;
import com.elaina.search.ai.runtime.usage.TaskTokenBudget;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.script.ScriptDevLimits;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.enums.ScriptDevKindEnum;
import com.elaina.search.script.doctor.ScriptDoctorTools;
import com.elaina.search.script.doctor.generate.ScriptSandbox;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 站点探查器测试：摘要输出不合法时重试，用量并入探查结果，空结论直接失败。
 *
 * @author elaina
 */
class AgentSiteProfilerTest {

    private static final String VALID_PROFILE = """
            {"siteName":"示例站","baseUrl":"https://example.com",
             "listPageUrl":"https://example.com/list?q=x","listItemSelector":".item"}
            """;

    @Test
    @DisplayName("摘要第一次不合法会重试，用量合并探查和摘要")
    void should_retry_invalid_profile_and_merge_usage() {
        AtomicInteger summaryCalls = new AtomicInteger();
        List<String> systemPrompts = new ArrayList<>();
        List<String> userPrompts = new ArrayList<>();
        LlmProvider provider = new LlmProvider() {
            @Override
            public String modelName() {
                return "fake-doctor";
            }

            @Override
            public boolean available() {
                return true;
            }

            @Override
            public String complete(String systemPrompt, String userPrompt) {
                return VALID_PROFILE;
            }

            @Override
            public Completion completeWithUsage(String systemPrompt, String userPrompt) {
                systemPrompts.add(systemPrompt);
                userPrompts.add(userPrompt);
                if (summaryCalls.getAndIncrement() == 0) {
                    return new Completion("不是 JSON", new ModelUsage(3, 1, 4, 0, 0));
                }
                return new Completion(VALID_PROFILE, new ModelUsage(5, 2, 7, 0, 0));
            }
        };

        AgentSiteProfiler profiler = profiler(provider, "探查记录：列表页 .item");
        TaskTokenBudget budget = new TaskTokenBudget(1_000);

        SiteProfilingResult result = profiler.profile(new SiteProbeRequest("demo",
                ScriptDevKindEnum.NEW, "https://example.com", "搜索插画", 1L), budget);

        assertEquals("示例站", result.profile().siteName());
        assertEquals(15 + 4 + 7, result.usage().totalTokens());
        assertEquals(4, result.modelCalls());
        // 预算只统计摘要调用：探查循环被 mock，真实实现会在循环内计入预算
        assertEquals(11, budget.usedTokens());
        // 重试仍要看到完整字段定义，否则模型会自己编造字段名
        assertTrue(systemPrompts.get(1).contains("siteName"), systemPrompts.get(1));
        assertTrue(userPrompts.get(1).contains("上一次输出无法解析"), userPrompts.get(1));
    }

    @Test
    @DisplayName("探查没有结论时直接失败，不进入摘要调用")
    void should_fail_when_probe_has_no_content() {
        AgentSiteProfiler profiler = profiler(new FakeProvider(VALID_PROFILE), "");

        BusinessException error = assertThrows(BusinessException.class,
                () -> profiler.profile(new SiteProbeRequest("demo", ScriptDevKindEnum.NEW,
                        "https://example.com", "", 1L), new TaskTokenBudget(1_000)));

        assertEquals(ErrorCode.OPERATION_ERROR.getCode(), error.getCode());
    }

    private AgentSiteProfiler profiler(LlmProvider provider, String probeContent) {
        LlmProviderRegistry registry = mock(LlmProviderRegistry.class);
        when(registry.available(LlmRole.DOCTOR)).thenReturn(true);
        when(registry.get(LlmRole.DOCTOR)).thenReturn(provider);
        when(registry.getChatModel(LlmRole.DOCTOR)).thenReturn(mock(
                dev.langchain4j.model.chat.ChatModel.class));

        AgentLoop loop = mock(AgentLoop.class);
        when(loop.run(any(AgentLoopRequest.class))).thenReturn(new AgentLoopResult(
                probeContent, new ModelUsage(10, 5, 15, 0, 0), 2, 1,
                AgentStopReason.COMPLETED, null));

        return new AgentSiteProfiler(registry, ScriptDevLimits.DEFAULT, loop,
                request -> ToolResult.untouched(request == null ? "" : request.content()),
                mock(ScriptDoctorTools.class), mock(SpillReadTool.class),
                mock(ScriptSandbox.class));
    }

    /**
     * 只返回固定摘要的假提供者。
     */
    private static final class FakeProvider implements LlmProvider {

        private final String output;

        private FakeProvider(String output) {
            this.output = output;
        }

        @Override
        public String modelName() {
            return "fake-doctor";
        }

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public String complete(String systemPrompt, String userPrompt) {
            return output;
        }

        @Override
        public Completion completeWithUsage(String systemPrompt, String userPrompt) {
            return new Completion(output, ModelUsage.EMPTY);
        }
    }
}
