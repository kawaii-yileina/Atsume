package com.elaina.search.script.analyze;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mozilla.javascript.CompilerEnvirons;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.Parser;
import org.mozilla.javascript.RhinoException;

/**
 * 脚本语言边界测试：提示词和语法错误说明必须来自同一份规则。
 *
 * @author elaina
 */
class ScriptLanguageGuideTest {

    @Test
    @DisplayName("提示词覆盖所有受限语法")
    void should_render_all_rules() {
        String guidance = ScriptLanguageGuide.promptGuidance();

        assertTrue(guidance.contains("async/await"));
        assertTrue(guidance.contains("class"));
        assertTrue(guidance.contains("import/export"));
        assertTrue(guidance.contains("http.get"));
    }

    @Test
    @DisplayName("async 解析失败时给出可执行说明")
    void should_explain_async_failure() {
        String source = "async function load() { await 1; }";
        String message;
        try {
            CompilerEnvirons environs = new CompilerEnvirons();
            environs.setLanguageVersion(Context.VERSION_ES6);
            new Parser(environs).parse(source, "atsume-script", 1);
            message = "no error";
        } catch (RhinoException e) {
            message = ScriptLanguageGuide.describe(e, source);
        }

        assertTrue(message.contains("async/await"), message);
        assertTrue(message.contains("http.get"), message);
    }
}
