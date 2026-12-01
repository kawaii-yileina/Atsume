package com.elaina.search.script.doctor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.script.doctor.pipeline.FailureCause;
import com.elaina.search.script.doctor.pipeline.PipelineContext;
import com.elaina.search.script.doctor.pipeline.StepOutcome;
import com.elaina.search.script.doctor.pipeline.engine.PipelineRecorder;
import com.elaina.search.script.doctor.pipeline.step.SandboxTestStep;
import com.elaina.search.script.doctor.probe.SourceReachabilityProbe;
import com.elaina.search.script.engine.ScriptHttpEvidence;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.test.ScriptTestRunner;
import com.elaina.search.script.test.ScriptTestValidator;
import com.elaina.search.script.test.TestExecution;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 沙箱实测归因测试：可选接口 503 但站点首页可达时，应判脚本缺陷并允许重写。
 *
 * @author elaina
 */
class SandboxTestStepTest {

    @Test
    @DisplayName("只有接口 503 但首页可达：判脚本缺陷而不是源站不可用")
    void should_classify_partial_503_as_script_defect() {
        assertEquals(FailureCause.SCRIPT_DEFECT, outcomeFor(503).cause());
    }

    @Test
    @DisplayName("只有接口 403 但首页可达：判脚本缺陷而不是拒绝访问")
    void should_classify_partial_403_as_script_defect() {
        assertEquals(FailureCause.SCRIPT_DEFECT, outcomeFor(403).cause());
    }

    @Test
    @DisplayName("首页也不可达时，失败信息要带上具体请求路径和状态码")
    void should_include_failed_path_when_source_unreachable() {
        StepOutcome.Fail fail = outcomeFor(503, false);

        assertEquals(FailureCause.SOURCE_UNAVAILABLE, fail.cause());
        assertTrue(fail.summary().contains("/wp-admin/admin-ajax.php"), fail.summary());
        assertTrue(fail.summary().contains("HTTP 503"), fail.summary());
    }

    @Test
    @DisplayName("后续关键词被熔断器短路时，仍用前一次执行里的 503 证据定位路径")
    void should_keep_failed_evidence_when_later_keyword_is_blocked() {
        ScriptProperties properties = new ScriptProperties();
        ScriptTestRunner testRunner = mock(ScriptTestRunner.class);
        ScriptTestValidator testValidator = mock(ScriptTestValidator.class);
        PipelineRecorder recorder = mock(PipelineRecorder.class);
        SourceReachabilityProbe reachabilityProbe = mock(SourceReachabilityProbe.class);
        when(reachabilityProbe.isReachable("example.com")).thenReturn(true);

        ScriptHttpEvidence firstEvidence = new ScriptHttpEvidence();
        firstEvidence.record("example.com", "/category/demo/", 200, "html", "text/html");
        firstEvidence.record("example.com", "/", "s=demo", 503, "", "text/html");
        TestExecution first = new TestExecution(true, Map.of("items", List.of()), null, 10L,
                firstEvidence);
        TestExecution blocked = new TestExecution(false, Map.of(),
                "站点 example.com 刚返回 429/503，已暂停请求 2 分钟", 0L, new ScriptHttpEvidence());
        when(testRunner.execute(anyString(), anyString(), anyString()))
                .thenReturn(first, blocked);

        SandboxTestStep step = new SandboxTestStep(properties, testRunner, testValidator,
                recorder, reachabilityProbe);
        StepOutcome outcome = step.execute(context());

        assertTrue(outcome instanceof StepOutcome.Fail);
        StepOutcome.Fail fail = (StepOutcome.Fail) outcome;
        assertEquals(FailureCause.SCRIPT_DEFECT, fail.cause());
        assertTrue(fail.summary().contains("/?s=demo"), fail.summary());
    }

    private StepOutcome.Fail outcomeFor(int status) {
        return outcomeFor(status, true);
    }

    private StepOutcome.Fail outcomeFor(int status, boolean reachable) {
        ScriptProperties properties = new ScriptProperties();
        ScriptTestRunner testRunner = mock(ScriptTestRunner.class);
        ScriptTestValidator testValidator = mock(ScriptTestValidator.class);
        PipelineRecorder recorder = mock(PipelineRecorder.class);
        SourceReachabilityProbe reachabilityProbe = mock(SourceReachabilityProbe.class);
        when(reachabilityProbe.isReachable("example.com")).thenReturn(reachable);

        ScriptHttpEvidence evidence = new ScriptHttpEvidence();
        evidence.record("example.com", "/wp-admin/admin-ajax.php", status, "", "text/html");
        when(testRunner.execute(anyString(), anyString(), anyString()))
                .thenReturn(new TestExecution(true, Map.of("items", List.of()), null, 10L,
                        evidence));

        SandboxTestStep step = new SandboxTestStep(properties, testRunner, testValidator,
                recorder, reachabilityProbe);
        StepOutcome outcome = step.execute(context());

        assertTrue(outcome instanceof StepOutcome.Fail);
        return (StepOutcome.Fail) outcome;
    }

    private PipelineContext context() {
        ScriptDevTask task = new ScriptDevTask();
        task.setRequirement("图集");
        ScriptMeta meta = new ScriptMeta();
        meta.setName("demo");
        meta.setAllowedHosts(List.of("example.com"));
        meta.setTestKeywords(List.of("丝袜", "美女"));
        PipelineContext context = new PipelineContext(task, 1, 1, () -> false, "", "script",
                List.of());
        context.setRevisionId(6L);
        context.setScriptName("demo");
        context.setMeta(meta);
        context.setGeneratedContent("function search() { return { items: [] }; }");
        return context;
    }
}
