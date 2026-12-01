package com.elaina.search.ai.runtime.usage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TaskTokenBudgetTest {

    @Test
    @DisplayName("累计用量，超限时抛出带用量的异常")
    void should_fail_when_limit_exceeded() {
        TaskTokenBudget budget = new TaskTokenBudget(100);
        budget.consume(new ModelUsage(30, 10, 40, 0, 0));

        TokenBudgetExceededException error = assertThrows(TokenBudgetExceededException.class,
                () -> budget.consume(new ModelUsage(50, 20, 70, 0, 0)));

        assertEquals(110, error.usedTokens());
        assertEquals(100, error.limitTokens());
        assertEquals(110, budget.usedTokens());
        assertEquals(0, budget.remainingTokens());
    }

    @Test
    @DisplayName("小于等于 0 表示不限制")
    void should_not_limit_when_zero() {
        TaskTokenBudget budget = new TaskTokenBudget(TaskTokenBudget.UNLIMITED);
        budget.consume(new ModelUsage(1_000_000, 0, 1_000_000, 0, 0));

        assertTrue(!budget.limited());
        assertEquals(Long.MAX_VALUE, budget.remainingTokens());
    }

    @Test
    @DisplayName("缺少总量时用输入加输出补算")
    void should_fallback_to_input_plus_output() {
        TaskTokenBudget budget = new TaskTokenBudget(10);
        budget.consume(new ModelUsage(3, 2, 0, 0, 0));

        assertEquals(5, budget.usedTokens());
    }
}
