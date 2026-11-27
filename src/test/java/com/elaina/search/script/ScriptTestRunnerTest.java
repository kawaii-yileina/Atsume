package com.elaina.search.script;
import com.elaina.search.script.engine.GalleryScriptEngine;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.test.ScriptTestRunner;
import com.elaina.search.script.test.ScriptTestValidator;
import com.elaina.search.script.test.ScriptDetailTestResult;
import com.elaina.search.script.test.TestExecution;

import com.elaina.search.config.script.ScriptProperties;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 沙箱测试执行器测试：离线脚本真跑 + 失败隔离（不发真实 HTTP）
 *
 * @author elaina
 */
class ScriptTestRunnerTest {

    private final ScriptTestRunner runner =
            new ScriptTestRunner(new GalleryScriptEngine(new ScriptProperties()));

    private static final String OFFLINE_SCRIPT = """
            /* atsume-script
            {"name":"t","searchType":"illustration","allowedHosts":["example.com"]}
            */
            function search(keyword, page, opts) {
              return { items: [ { title: keyword, url: 'https://example.com/' + encodeURIComponent(keyword) } ] };
            }
            """;

    @Test
    @DisplayName("离线脚本可执行，双关键词产出不同结果")
    void should_execute_offline_script() {
        TestExecution first = runner.execute("t", OFFLINE_SCRIPT, "elaina");
        TestExecution second = runner.execute("t", OFFLINE_SCRIPT, "rem");
        assertTrue(first.success());
        assertTrue(second.success());
        assertTrue(new ScriptTestValidator().validate(
                scriptMeta(), first, second).passed());
    }

    @Test
    @DisplayName("抛错脚本被判定为执行失败，不向外抛")
    void should_capture_execution_failure() {
        String failing = OFFLINE_SCRIPT.replace("return { items:",
                "if (keyword === 'x') { throw new Error('boom'); } return { items:");
        TestExecution execution = runner.execute("t", failing, "x");
        assertFalse(execution.success());
    }

    @Test
    @DisplayName("detail 可离线试跑；没有 detail 时返回 skipped")
    void should_execute_detail_or_skip() {
        String withDetail = OFFLINE_SCRIPT + """

                function detail(url) {
                  return {
                    summary: { contentType: 'anime', title: 'demo' },
                    units: [ { type: 'EPISODE', index: 1, title: '1', url: 'https://example.com/1.m3u8' } ],
                    resources: []
                  };
                }
                """;
        ScriptDetailTestResult done = runner.executeDetail("t", withDetail, "https://example.com/detail/1");
        assertFalse(done.skipped());
        assertTrue(done.execution().success());

        ScriptDetailTestResult skipped = runner.executeDetail("t", OFFLINE_SCRIPT, "https://example.com/detail/1");
        assertTrue(skipped.skipped());
    }

    @Test
    @DisplayName("meta 可声明验证页忽略选择器和忽略文案")
    void should_parse_challenge_policy_meta() {
        ScriptMeta meta = com.elaina.search.script.model.ScriptMetaParser.parse("""
                /* atsume-script
                {"name":"t","searchType":"anime","allowedHosts":["example.com"],
                 "challengeIgnoreSelectors":["#loginForm"],
                 "challengeIgnoreText":["请输入验证码"]}
                */
                function search() { return { items: [] }; }
                """);
        assertTrue(meta.getChallengeIgnoreSelectors().contains("#loginForm"));
        assertTrue(meta.getChallengeIgnoreText().contains("请输入验证码"));
    }

    private ScriptMeta scriptMeta() {
        ScriptMeta meta = new ScriptMeta();
        meta.setName("t");
        meta.setSearchType("illustration");
        meta.setAllowedHosts(java.util.List.of("example.com"));
        return meta;
    }
}
