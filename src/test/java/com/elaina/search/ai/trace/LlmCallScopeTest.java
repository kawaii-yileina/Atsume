package com.elaina.search.ai.trace;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 模型调用作用域测试：嵌套打开后关闭要恢复外层，不能把任务归属串到其他调用。
 *
 * @author elaina
 */
class LlmCallScopeTest {

    @Test
    @DisplayName("嵌套作用域关闭后恢复外层")
    void should_restore_outer_scope() {
        assertEquals(LlmCallContext.NONE, LlmCallScope.current());

        try (LlmCallScope.Handle outer = LlmCallScope.open(
                LlmCallContext.scriptTask(7L, 1))) {
            assertEquals(7L, LlmCallScope.current().taskId());

            try (LlmCallScope.Handle inner = LlmCallScope.open(
                    LlmCallContext.scriptTask(7L, 2).withStep(2, "GENERATE"))) {
                assertEquals(2, LlmCallScope.current().roundNo());
                assertEquals("GENERATE", LlmCallScope.current().stepId());
            }

            assertEquals(1, LlmCallScope.current().roundNo());
            assertEquals(null, LlmCallScope.current().stepId());
        }

        assertEquals(LlmCallContext.NONE, LlmCallScope.current());
    }

    @Test
    @DisplayName("重复关闭句柄不会误删外层作用域")
    void should_close_once() {
        LlmCallScope.Handle outer = LlmCallScope.open(LlmCallContext.chat("session-a"));
        LlmCallScope.Handle inner = LlmCallScope.open(LlmCallContext.chat("session-b"));

        inner.close();
        inner.close();

        assertEquals("session-a", LlmCallScope.current().sessionKey());
        outer.close();
        assertEquals(LlmCallContext.NONE, LlmCallScope.current());
    }
}
