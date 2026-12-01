package com.elaina.search.ai.agent;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AgentPromptsTest {

    @Test
    @DisplayName("探查预算说明包含轮次上限和抓取次数上限")
    void should_render_probe_budget_rules() {
        String rules = AgentPrompts.probeBudgetRules(8, 8);

        assertTrue(rules.contains("最多 8 轮"));
        assertTrue(rules.contains("最多 8 次"));
        assertTrue(rules.contains("未确认"));
    }

    @Test
    @DisplayName("轮次上限非法时仍给出可读数字")
    void should_render_probe_budget_with_small_rounds() {
        String rules = AgentPrompts.probeBudgetRules(1, 1);

        assertTrue(rules.contains("最多 1 轮"));
        assertTrue(rules.contains("最多 1 次"));
    }
}
