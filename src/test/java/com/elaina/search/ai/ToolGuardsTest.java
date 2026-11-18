package com.elaina.search.ai;
import com.elaina.search.ai.tools.ToolGuards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.invocation.InvocationContext;
import dev.langchain4j.invocation.InvocationParameters;
import dev.langchain4j.service.tool.AiServiceTool;
import dev.langchain4j.service.tool.ToolExecutionResult;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 工具无进展保护测试（P1）：相同 (工具, 参数) 重复超过阈值即回灌提示，不同参数不误伤
 *
 * @author elaina
 */
class ToolGuardsTest {

    static class FakeTools {

        @Tool("echo the text")
        public String echo(@P("text") String text) {
            return "echo:" + text;
        }
    }

    private ToolExecutionRequest request(String text) {
        return ToolExecutionRequest.builder()
                .id("call-" + text).name("echo").arguments("{\"text\":\"" + text + "\"}").build();
    }

    private InvocationContext context() {
        InvocationContext context = mock(InvocationContext.class);
        when(context.invocationParameters()).thenReturn(new InvocationParameters());
        return context;
    }

    @Test
    @DisplayName("相同参数重复超过阈值：回灌提示且不再执行")
    void should_block_repeated_identical_calls() {
        List<AiServiceTool> tools = ToolGuards.withNoProgressGuard(List.of(new FakeTools()), 2);
        assertNotNull(tools);
        assertEquals(1, tools.size());
        InvocationContext context = context();

        assertEquals("echo:a", tools.get(0).toolExecutor().executeWithContext(request("a"), context).resultText());
        assertEquals("echo:a", tools.get(0).toolExecutor().executeWithContext(request("a"), context).resultText());
        ToolExecutionResult blocked = tools.get(0).toolExecutor().executeWithContext(request("a"), context);
        assertTrue(blocked.isError());
        assertTrue(blocked.resultText().contains("重复调用"));
    }

    @Test
    @DisplayName("不同参数不触发无进展保护")
    void should_allow_different_arguments() {
        List<AiServiceTool> tools = ToolGuards.withNoProgressGuard(List.of(new FakeTools()), 1);
        InvocationContext context = context();

        assertEquals("echo:a", tools.get(0).toolExecutor().executeWithContext(request("a"), context).resultText());
        assertEquals("echo:b", tools.get(0).toolExecutor().executeWithContext(request("b"), context).resultText());
    }
}
