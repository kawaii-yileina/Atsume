package com.elaina.search.script.doctor;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import com.elaina.search.ai.agent.AgentPrompts;

import dev.langchain4j.model.input.PromptTemplate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 系统提示词模板测试：语法限制、脚本契约和输出要求必须由运行时注入，而不是原样留下占位符。
 *
 * @author elaina
 */
class ScriptDoctorAgentPromptTest {

    @Test
    @DisplayName("语法规则、脚本契约与输出要求占位符都被注入且不残留")
    void should_inject_syntax_rules_into_system_message() {
        String systemText = render(AgentPrompts.SCRIPT_OUTPUT_FULL);

        assertTrue(systemText.contains("规则占位内容：禁止 async/await"), systemText);
        assertTrue(systemText.contains("契约占位内容：search(keyword, page, opts)"), systemText);
        assertTrue(systemText.contains(AgentPrompts.SCRIPT_OUTPUT_FULL.trim()), systemText);
        assertFalse(systemText.contains("{{scriptSyntaxRules}}"), systemText);
        assertFalse(systemText.contains("{{scriptContract}}"), systemText);
        assertFalse(systemText.contains("{{scriptOutputRules}}"), systemText);
    }

    @Test
    @DisplayName("编辑模式的输出要求要求提交编辑块而不是整篇脚本")
    void should_inject_edit_output_rules() {
        String systemText = render(AgentPrompts.SCRIPT_OUTPUT_EDIT);

        assertTrue(systemText.contains("<<<<<<< SEARCH"), systemText);
        assertFalse(systemText.contains("内容为完整脚本"), systemText);
    }

    private String render(String outputRules) {
        return PromptTemplate.from(AgentPrompts.SCRIPT_DOCTOR)
                .apply(Map.of(
                        "scriptSyntaxRules", "规则占位内容：禁止 async/await",
                        "scriptContract", "契约占位内容：search(keyword, page, opts)",
                        "scriptOutputRules", outputRules))
                .text();
    }
}
