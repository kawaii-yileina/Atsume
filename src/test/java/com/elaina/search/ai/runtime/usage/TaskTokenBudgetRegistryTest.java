package com.elaina.search.ai.runtime.usage;

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 任务预算登记测试：预算按代次绑定，旧代结束时不能清掉新代的预算。
 *
 * @author elaina
 */
class TaskTokenBudgetRegistryTest {

    @Test
    @DisplayName("旧代结束不删除新代预算")
    void should_keep_newer_generation_budget() {
        TaskTokenBudgetRegistry registry = new TaskTokenBudgetRegistry();
        registry.begin(7L, 1_000, 1);
        TaskTokenBudget second = registry.begin(7L, 1_000, 2);

        registry.end(7L, 1);

        assertSame(second, registry.current(7L));
    }

    @Test
    @DisplayName("当前代结束会删除预算，后续读取退化为不限额临时预算")
    void should_release_budget_of_current_generation() {
        TaskTokenBudgetRegistry registry = new TaskTokenBudgetRegistry();
        TaskTokenBudget budget = registry.begin(7L, 1_000, 3);

        registry.end(7L, 3);

        assertNotSame(budget, registry.current(7L));
    }
}
