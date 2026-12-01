package com.elaina.search.script;
import com.elaina.search.script.analyze.AstStaticAnalyzer;

import java.util.List;

import com.elaina.search.config.script.ScriptProperties;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AST 静态分析器测试（A4.1 §9.3 L1）：逃逸口拦截、元数据强制、硬编码凭据检出
 *
 * @author elaina
 */
class ScriptStaticAnalyzerTest {

    private final AstStaticAnalyzer analyzer = new AstStaticAnalyzer(new ScriptProperties());

    private static final String VALID = """
            /* atsume-script
            {"name":"demo","searchType":"illustration","displayName":"示例","requiresAuth":false,
             "allowedHosts":["example.com"]}
            */
            function search(keyword, page, opts) {
              var resp = JSON.parse(http.get('https://example.com/api?q=' + encodeURIComponent(keyword)));
              return { items: [{ title: keyword, url: 'https://example.com/x' }] };
            }
            """;

    private String scriptWith(String bodyLine) {
        return """
                /* atsume-script
                {"name":"demo","searchType":"illustration","displayName":"示例","requiresAuth":false,
                 "allowedHosts":["example.com"]}
                */
                function search(keyword, page, opts) {
                  %s
                  return { items: [] };
                }
                """.formatted(bodyLine);
    }

    @Test
    @DisplayName("合法脚本通过静态扫描")
    void should_pass_valid_script() {
        assertTrue(analyzer.analyze(VALID).passed());
    }

    @Test
    @DisplayName("Java 互操作逃逸口一律拦截")
    void should_block_java_interop() {
        List<String> escapeHatches = List.of(
                "var x = Java.type('java.lang.Runtime');",
                "var p = Packages.java.lang.Runtime.getRuntime();",
                "var r = java.lang.Runtime.getRuntime();",
                "System.exit(0);",
                "var c = Class.forName('java.lang.Runtime');");
        for (String line : escapeHatches) {
            assertFalse(analyzer.analyze(scriptWith(line)).passed(), "应拦截: " + line);
        }
    }

    @Test
    @DisplayName("缺少 allowedHosts 声明被拦截")
    void should_require_allowed_hosts() {
        String noHosts = """
                /* atsume-script
                {"name":"demo","searchType":"illustration","displayName":"示例","requiresAuth":false}
                */
                function search(keyword, page, opts) { return { items: [] }; }
                """;
        assertFalse(analyzer.analyze(noHosts).passed());
    }

    @Test
    @DisplayName("缺少元数据或 search 函数被拦截")
    void should_require_meta_and_search() {
        assertFalse(analyzer.analyze("function search(k, p, o) { return {}; }").passed());
        String noSearch = """
                /* atsume-script
                {"name":"demo","searchType":"illustration","allowedHosts":["example.com"]}
                */
                var x = 1;
                """;
        assertFalse(analyzer.analyze(noSearch).passed());
    }

    @Test
    @DisplayName("硬编码凭据被检出")
    void should_detect_hardcoded_credential() {
        assertFalse(analyzer.analyze(scriptWith(
                "var h = { 'Cookie': 'PHPSESSID=abcdef1234567890' };")).passed());
    }

    @Test
    @DisplayName("脚本里调用 Agent 工具名时给出替换建议")
    void should_reject_agent_tool_call() {
        var result = analyzer.analyze(scriptWith("var html = fetchPage('https://example.com');"));
        assertFalse(result.passed());
        assertTrue(result.violations().stream()
                        .anyMatch(text -> text.contains("fetchPage") && text.contains("http.get")),
                () -> String.join("\n", result.violations()));
    }

    @Test
    @DisplayName("ES6 常用语法能通过静态扫描")
    void should_accept_es6_syntax() {
        String es6 = scriptWith("""
                const base = 'https://example.com/api';
                const parts = [...['a', 'b']];
                const query = parts?.length ?? 0;
                return { items: [{ title: query + keyword, url: base }] };""");
        assertTrue(analyzer.analyze(es6).passed());
    }

    @Test
    @DisplayName("async/await 给出可执行的拒绝原因")
    void should_explain_async_rejection() {
        var result = analyzer.analyze(scriptWith(
                "async function load() { await http.get('https://example.com'); }"));
        assertFalse(result.passed());
        assertTrue(result.violations().stream().anyMatch(text -> text.contains("async/await")),
                () -> String.join("\n", result.violations()));
    }

    @Test
    @DisplayName("class 给出可执行的拒绝原因")
    void should_explain_class_rejection() {
        var result = analyzer.analyze(scriptWith("class Loader { }"));
        assertFalse(result.passed());
        assertTrue(result.violations().stream().anyMatch(text -> text.contains("class")),
                () -> String.join("\n", result.violations()));
    }

    @Test
    @DisplayName("语法错误被拦截")
    void should_block_syntax_error() {
        var result = analyzer.analyze(scriptWith("function ( {"));
        assertFalse(result.passed());
        assertTrue(result.violations().stream().anyMatch(text -> text.contains("脚本语法错误")));
    }
}
