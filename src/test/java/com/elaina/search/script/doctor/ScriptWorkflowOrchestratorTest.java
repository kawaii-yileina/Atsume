package com.elaina.search.script.doctor;

import com.elaina.search.script.doctor.generate.GeneratedScript;
import com.elaina.search.script.doctor.generate.ScriptGenerator;
import com.elaina.search.ai.runtime.usage.TaskTokenBudgetRegistry;
import com.elaina.search.script.doctor.FixTargetResolver;
import com.elaina.search.script.doctor.pipeline.PipelineResult;
import com.elaina.search.script.doctor.pipeline.graph.ScriptPipelineNodeId;
import com.elaina.search.script.doctor.pipeline.graph.WorkflowGraph;
import com.elaina.search.script.doctor.pipeline.engine.PipelineRecorder;
import com.elaina.search.script.doctor.pipeline.engine.ScriptPipelineConfiguration;
import com.elaina.search.script.doctor.pipeline.engine.ScriptWorkflowOrchestrator;
import com.elaina.search.script.doctor.pipeline.engine.StepExecutor;
import com.elaina.search.script.doctor.pipeline.engine.WorkflowExecutor;
import com.elaina.search.script.doctor.pipeline.step.AiReviewStep;
import com.elaina.search.script.doctor.pipeline.step.GenerateStep;
import com.elaina.search.script.doctor.pipeline.step.PaginationStep;
import com.elaina.search.script.doctor.pipeline.step.QualityGateStep;
import com.elaina.search.script.doctor.pipeline.step.SandboxTestStep;
import com.elaina.search.script.doctor.probe.SourceReachabilityProbe;
import com.elaina.search.script.doctor.pipeline.step.StaticCheckStep;
import com.elaina.search.script.doctor.review.ReviewVerdict;
import com.elaina.search.script.doctor.review.ScriptReviewer;

import java.util.List;
import java.util.Map;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.enums.ScriptDevTaskStatusEnum;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.script.analyze.ScriptStaticAnalyzer;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.test.ScriptTestRunner;
import com.elaina.search.script.test.ScriptTestValidator;
import com.elaina.search.script.test.pagination.PaginationReport;
import com.elaina.search.script.test.pagination.ScriptPaginationVerifier;
import com.elaina.search.script.analyze.StaticAnalysisResult;
import com.elaina.search.script.engine.ScriptHttpEvidence;
import com.elaina.search.script.test.TestExecution;
import com.elaina.search.script.test.TestReport;
import com.elaina.search.script.quality.QualityEvaluator;
import com.elaina.search.script.quality.QualityReport;
import com.elaina.search.service.script.ScriptDevTaskService;
import com.elaina.search.service.script.ScriptRevisionService;
import com.elaina.search.service.script.ScriptRevisionStepService;
import com.elaina.search.service.script.ScriptSourceService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 脚本开发工作流行为测试：覆盖成功、失败重试、轮次耗尽、取消和分页警告。
 *
 * 这些用例锁住阶段推进、修订状态和任务终态，防止后续改动破坏既有行为。
 *
 * @author elaina
 */
class ScriptWorkflowOrchestratorTest {

    private static final String VALID_SCRIPT = """
            /* atsume-script
            {"name":"demo","searchType":"illustration","displayName":"示例","requiresAuth":false,
             "allowedHosts":["example.com"]}
            */
            function search(keyword, page, opts) {
              return { items: [{ title: keyword, url: 'https://example.com/' + keyword }] };
            }
            """;

    private ScriptProperties properties;

    private ScriptGenerator generator;

    private ScriptReviewer reviewer;

    private ScriptStaticAnalyzer staticAnalyzer;

    private ScriptTestRunner testRunner;

    private ScriptTestValidator testValidator;

    private ScriptPaginationVerifier paginationVerifier;

    private QualityEvaluator qualityEvaluator;

    private ScriptDevTaskService devTaskService;

    private ScriptRevisionService revisionService;

    private ScriptWorkflowOrchestrator orchestrator;

    @BeforeEach
    void setUp() {
        properties = new ScriptProperties();
        generator = mock(ScriptGenerator.class);
        reviewer = mock(ScriptReviewer.class);
        staticAnalyzer = mock(ScriptStaticAnalyzer.class);
        testRunner = mock(ScriptTestRunner.class);
        testValidator = mock(ScriptTestValidator.class);
        paginationVerifier = mock(ScriptPaginationVerifier.class);
        qualityEvaluator = mock(QualityEvaluator.class);
        devTaskService = mock(ScriptDevTaskService.class);
        revisionService = mock(ScriptRevisionService.class);
        ScriptRevisionStepService revisionStepService = mock(ScriptRevisionStepService.class);
        ScriptSourceService sourceService = mock(ScriptSourceService.class);
        ScriptRegistry registry = mock(ScriptRegistry.class);
        SourceReachabilityProbe reachabilityProbe = mock(SourceReachabilityProbe.class);

        PipelineRecorder recorder = new PipelineRecorder(devTaskService, revisionService,
                revisionStepService);
        TaskTokenBudgetRegistry tokenBudgetRegistry =
                new com.elaina.search.ai.runtime.usage.TaskTokenBudgetRegistry();
        FixTargetResolver fixTargetResolver = new FixTargetResolver(sourceService, registry);
        // 直接用生产配置装配工作流图，避免测试里再维护一份流程定义
        WorkflowGraph graph = new ScriptPipelineConfiguration().scriptDevelopmentWorkflow(
                new GenerateStep(generator, recorder),
                new StaticCheckStep(staticAnalyzer, recorder),
                new AiReviewStep(reviewer, recorder, tokenBudgetRegistry),
                new SandboxTestStep(properties, testRunner, testValidator, recorder,
                        reachabilityProbe),
                new PaginationStep(properties, paginationVerifier, recorder),
                new QualityGateStep(qualityEvaluator, recorder));
        WorkflowExecutor executor = new WorkflowExecutor(new StepExecutor(recorder), graph);
        orchestrator = new ScriptWorkflowOrchestrator(properties, generator, executor, recorder,
                devTaskService, fixTargetResolver, tokenBudgetRegistry);

        when(generator.available()).thenReturn(true);
        when(devTaskService.getById(1L)).thenReturn(task());
        when(revisionService.create(any())).thenAnswer(invocation -> {
            ScriptRevision revision = invocation.getArgument(0);
            revision.setId(100L);
            return revision;
        });
        when(staticAnalyzer.analyze(anyString())).thenReturn(StaticAnalysisResult.pass());
        when(reviewer.review(anyString(), anyBoolean(), any())).thenReturn(
                new ReviewVerdict(true, List.of(), "m"));
        when(testRunner.execute(anyString(), anyString(), anyString())).thenAnswer(invocation -> {
            String keyword = invocation.getArgument(2);
            return new TestExecution(true, Map.of("items",
                    List.of(Map.of("title", keyword, "url", "https://example.com/" + keyword))), null, 5L);
        });
        when(testValidator.validate(any(), any(), any())).thenReturn(TestReport.pass(1, 1));
        when(paginationVerifier.verify(any(), anyString(), anyString(), any())).thenReturn(
                PaginationReport.pass("kw", List.of(
                        new PaginationReport.PageSnapshot(20, 1, 24),
                        new PaginationReport.PageSnapshot(20, 2, 24)), List.of()));
        when(qualityEvaluator.evaluate(any(), any())).thenReturn(new QualityReport(true, 90, List.of("ok")));
    }

    private ScriptDevTask task() {
        ScriptDevTask task = new ScriptDevTask();
        task.setId(1L);
        task.setKind("NEW");
        task.setTargetUrl("https://example.com");
        return task;
    }

    @Test
    @DisplayName("全链路通过：修订进入 READY_TO_APPLY，任务成功")
    void should_succeed_private() {
        when(generator.generate(any())).thenReturn(new GeneratedScript(VALID_SCRIPT, "m", 1L));

        PipelineResult result = orchestrator.run(1L);

        assertTrue(result.success());
        assertEquals(100L, result.revisionId());
        verify(revisionService).updateStatus(100L, ScriptRevisionStatusEnum.READY_TO_APPLY);
        verify(devTaskService).markSucceeded(1L);
    }

    @Test
    @DisplayName("生成结果通过后直接进入 READY_TO_APPLY")
    void should_ignore_legacy_visibility() {
        when(devTaskService.getById(1L)).thenReturn(task());
        when(generator.generate(any())).thenReturn(new GeneratedScript(VALID_SCRIPT, "m", 1L));

        orchestrator.run(1L);

        verify(revisionService).updateStatus(100L, ScriptRevisionStatusEnum.READY_TO_APPLY);
    }

    @Test
    @DisplayName("静态扫描失败后重新生成，第二轮通过")
    void should_revise_after_static_failure() {
        when(staticAnalyzer.analyze(anyString()))
                .thenReturn(StaticAnalysisResult.fail(List.of("bad")))
                .thenReturn(StaticAnalysisResult.pass());
        when(generator.generate(any())).thenReturn(new GeneratedScript(VALID_SCRIPT, "m", 1L));

        PipelineResult result = orchestrator.run(1L);

        assertTrue(result.success());
        verify(generator, times(2)).generate(any());
    }

    @Test
    @DisplayName("轮次耗尽后任务失败")
    void should_fail_after_max_rounds() {
        properties.setDevMaxRounds(2);
        when(staticAnalyzer.analyze(anyString())).thenReturn(StaticAnalysisResult.fail(List.of("bad")));
        when(generator.generate(any())).thenReturn(new GeneratedScript(VALID_SCRIPT, "m", 1L));

        PipelineResult result = orchestrator.run(1L);

        assertFalse(result.success());
        verify(devTaskService).markFailed(eq(1L), anyString());
    }

    @Test
    @DisplayName("源站 503：终止任务、保留当前脚本并写入续跑点，不重新生成")
    void should_stop_with_resume_point_on_source_unavailable() {
        ScriptHttpEvidence evidence = new ScriptHttpEvidence();
        evidence.record(503, "maintenance", "text/html");
        when(testRunner.execute(anyString(), anyString(), anyString())).thenReturn(
                new TestExecution(false, Map.of(), "HTTP 503", 5L, evidence));
        when(generator.generate(any())).thenReturn(new GeneratedScript(VALID_SCRIPT, "m", 1L));

        PipelineResult result = orchestrator.run(1L);

        assertFalse(result.success());
        verify(generator, times(1)).generate(any());
        verify(devTaskService).markFailedWithResume(eq(1L), anyString(),
                eq(ScriptPipelineNodeId.TEST.getName()), eq(100L));
    }

    @Test
    @DisplayName("带续跑点重试：从 TEST 继续，复用原修订且不调用生成模型")
    void should_resume_from_failed_node_without_regenerating() {
        ScriptDevTask resumable = task();
        resumable.setResumeNode(ScriptPipelineNodeId.TEST.getName());
        resumable.setResumeRevisionId(100L);
        when(devTaskService.getById(1L)).thenReturn(resumable);

        ScriptRevision revision = new ScriptRevision();
        revision.setId(100L);
        revision.setScriptName("demo");
        revision.setContent(VALID_SCRIPT);
        when(revisionService.getById(100L)).thenReturn(revision);

        PipelineResult result = orchestrator.run(1L);

        assertTrue(result.success());
        verify(generator, times(0)).generate(any());
        verify(revisionService).updateStatus(100L, ScriptRevisionStatusEnum.READY_TO_APPLY);
        verify(devTaskService).markSucceeded(1L);
    }

    @Test
    @DisplayName("生成模型不可用时任务直接失败")
    void should_fail_when_generator_unavailable() {
        when(generator.available()).thenReturn(false);

        PipelineResult result = orchestrator.run(1L);

        assertFalse(result.success());
        verify(devTaskService).markFailed(1L, "生成模型不可用");
    }

    @Test
    @DisplayName("任务在开始前已取消：不生成、不标记成功")
    void should_stop_when_canceled() {
        ScriptDevTask canceled = task();
        canceled.setStatus(ScriptDevTaskStatusEnum.CANCELED.getValue());
        when(devTaskService.getById(1L)).thenReturn(canceled);

        PipelineResult result = orchestrator.run(1L);

        assertFalse(result.success());
        verify(generator, times(0)).generate(any());
        verify(devTaskService, times(0)).markSucceeded(1L);
    }

    @Test
    @DisplayName("脚本声明 testKeywords 时，优先使用站点适配关键词做沙箱实测")
    void should_use_meta_test_keywords() {
        String script = """
                /* atsume-script
                {"name":"demo","searchType":"illustration","displayName":"示例","requiresAuth":false,
                 "allowedHosts":["example.com"],"testKeywords":["alpha","beta"]}
                */
                function search(keyword, page, opts) {
                  return { items: [{ title: keyword, url: 'https://example.com/' + keyword }] };
                }
                """;
        when(generator.generate(any())).thenReturn(new GeneratedScript(script, "m", 1L));

        orchestrator.run(1L);

        verify(testRunner).execute(anyString(), anyString(), eq("alpha"));
        verify(testRunner).execute(anyString(), anyString(), eq("beta"));
    }

    @Test
    @DisplayName("分页验收失败会进入下一轮，第二轮通过后成功")
    void should_revise_after_pagination_failure() {
        when(paginationVerifier.verify(any(), anyString(), anyString(), any()))
                .thenReturn(PaginationReport.fail("kw",
                        List.of(new PaginationReport.PageSnapshot(20, 1, 24),
                                new PaginationReport.PageSnapshot(20, 2, 24)),
                        22, 21, List.of("第 2 页前 22 条和第 1 页重复，响应从第 21 条开始"), List.of()))
                .thenReturn(PaginationReport.pass("kw", List.of(
                        new PaginationReport.PageSnapshot(20, 1, 24),
                        new PaginationReport.PageSnapshot(20, 2, 24)), List.of()));
        when(generator.generate(any())).thenReturn(new GeneratedScript(VALID_SCRIPT, "m", 1L));

        PipelineResult result = orchestrator.run(1L);

        assertTrue(result.success());
        verify(generator, times(2)).generate(any());
        verify(revisionService).updateStatus(100L, ScriptRevisionStatusEnum.PAGINATION_FAILED);
        verify(devTaskService).markSucceeded(1L);
    }

    @Test
    @DisplayName("分页无法验证时标记警告，但不阻断启用")
    void should_mark_warning_when_pagination_skipped() {
        when(paginationVerifier.verify(any(), anyString(), anyString(), any()))
                .thenReturn(PaginationReport.skipped(List.of("试过的关键词都只有一页，已标记为未验证"), List.of()));
        when(generator.generate(any())).thenReturn(new GeneratedScript(VALID_SCRIPT, "m", 1L));

        PipelineResult result = orchestrator.run(1L);

        assertTrue(result.success());
        verify(devTaskService).markSucceededWithWarning(eq(1L), anyString());
        verify(devTaskService, times(0)).markSucceeded(1L);
        verify(revisionService).updateStatus(100L, ScriptRevisionStatusEnum.READY_TO_APPLY);
    }
}
