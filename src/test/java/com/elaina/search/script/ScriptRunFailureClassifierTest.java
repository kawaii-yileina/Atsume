package com.elaina.search.script;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Map;

import com.elaina.search.script.doctor.pipeline.FailureCause;
import com.elaina.search.script.engine.ScriptHttpEvidence;
import com.elaina.search.script.test.ScriptRunFailureClassifier;
import com.elaina.search.script.test.TestExecution;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 沙箱失败归因测试：状态码证据、超时、脚本错误和无法判断的情况。
 *
 * @author elaina
 */
class ScriptRunFailureClassifierTest {

    private TestExecution failed(String error, ScriptHttpEvidence evidence) {
        return new TestExecution(false, Map.of(), error, 10L, evidence);
    }

    @Test
    @DisplayName("证据里有 503：即使错误信息是脚本异常也归源站不可用")
    void should_use_http_evidence_first() {
        ScriptHttpEvidence evidence = new ScriptHttpEvidence();
        evidence.record("example.com", 503, "", "text/html");

        FailureCause cause = ScriptRunFailureClassifier.classify(
                failed("脚本 search 执行失败: 状态异常", evidence));

        assertEquals(FailureCause.SOURCE_UNAVAILABLE, cause);
    }

    @Test
    @DisplayName("同次执行既有 503 又有 2xx：不能判整站不可用")
    void should_not_treat_partial_503_as_source_outage() {
        ScriptHttpEvidence evidence = new ScriptHttpEvidence();
        evidence.record("example.com", "/wp-json/posts", 503, "", "text/html");
        evidence.record("example.com", "/tag/demo/", 200, "<html>ok</html>", "text/html");

        assertNull(ScriptRunFailureClassifier.classifyEvidence(
                new TestExecution(true, Map.of("items", java.util.List.of()), null, 10L,
                        evidence)));
    }

    @Test
    @DisplayName("同次执行既有 403 又有 2xx：不能判整站拒绝访问")
    void should_not_treat_partial_403_as_source_denied() {
        ScriptHttpEvidence evidence = new ScriptHttpEvidence();
        evidence.record("example.com", "/wp-admin/admin-ajax.php", 403, "", "text/html");
        evidence.record("example.com", "/tag/demo/", 200, "<html>ok</html>", "text/html");

        assertNull(ScriptRunFailureClassifier.classifyEvidence(
                new TestExecution(true, Map.of("items", java.util.List.of()), null, 10L,
                        evidence)));
    }

    @Test
    @DisplayName("证据里 401：归源站拒绝访问")
    void should_detect_denied() {
        ScriptHttpEvidence evidence = new ScriptHttpEvidence();
        evidence.record("example.com", 401, "", "text/html");

        assertEquals(FailureCause.SOURCE_DENIED,
                ScriptRunFailureClassifier.classify(failed("失败", evidence)));
    }

    @Test
    @DisplayName("脚本超时但页面能正常返回：归脚本缺陷")
    void should_treat_timeout_with_normal_page_as_script_defect() {
        ScriptHttpEvidence evidence = new ScriptHttpEvidence();
        evidence.record("example.com", 200, "<html>ok</html>", "text/html");

        FailureCause cause = ScriptRunFailureClassifier.classify(
                failed("脚本执行超时（10000ms）: demo", evidence));

        assertEquals(FailureCause.SCRIPT_DEFECT, cause);
    }

    @Test
    @DisplayName("脚本超时且有网络失败：归源站不可用")
    void should_treat_timeout_with_network_failure_as_source() {
        ScriptHttpEvidence evidence = new ScriptHttpEvidence();
        evidence.recordNetworkFailure();

        FailureCause cause = ScriptRunFailureClassifier.classify(
                failed("脚本执行超时（10000ms）: demo", evidence));

        assertEquals(FailureCause.SOURCE_UNAVAILABLE, cause);
    }

    @Test
    @DisplayName("脚本超时但没有任何请求证据：归证据不足")
    void should_treat_timeout_without_evidence_as_inconclusive() {
        assertEquals(FailureCause.INCONCLUSIVE,
                ScriptRunFailureClassifier.classify(
                        failed("脚本执行超时（10000ms）: demo", new ScriptHttpEvidence())));
    }

    @Test
    @DisplayName("编译失败：归脚本缺陷")
    void should_detect_compile_failure() {
        assertEquals(FailureCause.SCRIPT_DEFECT,
                ScriptRunFailureClassifier.classify("脚本编译失败: syntax error"));
    }

    @Test
    @DisplayName("执行成功：没有失败归因")
    void should_return_null_when_success() {
        assertNull(ScriptRunFailureClassifier.classify(
                new TestExecution(true, Map.of("items", java.util.List.of()), null, 5L)));
    }
}
