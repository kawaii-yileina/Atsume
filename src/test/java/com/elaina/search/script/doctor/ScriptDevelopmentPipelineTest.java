package com.elaina.search.script.doctor;
import com.elaina.search.script.doctor.generate.GeneratedScript;
import com.elaina.search.script.doctor.generate.ScriptGenerator;
import com.elaina.search.script.doctor.pipeline.PipelineResult;
import com.elaina.search.script.doctor.pipeline.ScriptDevelopmentPipeline;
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
import com.elaina.search.script.test.ScriptTestRunner;
import com.elaina.search.script.test.ScriptTestValidator;
import com.elaina.search.script.analyze.StaticAnalysisResult;
import com.elaina.search.script.test.TestExecution;
import com.elaina.search.script.test.TestReport;
import com.elaina.search.script.quality.QualityEvaluator;
import com.elaina.search.script.quality.QualityReport;
import com.elaina.search.service.script.ScriptDevTaskService;
import com.elaina.search.service.script.ScriptRevisionService;
import com.elaina.search.service.script.ScriptSourceService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 脚本开发流水线测试（A4.1 §9.15）：mock 生成器/审核器/分析器/测试器/评估器，覆盖各分支
 *
 * @author elaina
 */
class ScriptDevelopmentPipelineTest {

    private static final String VALID_SCRIPT = """
            /* nexus-script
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

    private QualityEvaluator qualityEvaluator;

    private ScriptDevTaskService devTaskService;

    private ScriptRevisionService revisionService;

    private ScriptDevelopmentPipeline pipeline;

    @BeforeEach
    void setUp() {
        properties = new ScriptProperties();
        generator = mock(ScriptGenerator.class);
        reviewer = mock(ScriptReviewer.class);
        staticAnalyzer = mock(ScriptStaticAnalyzer.class);
        testRunner = mock(ScriptTestRunner.class);
        testValidator = mock(ScriptTestValidator.class);
        qualityEvaluator = mock(QualityEvaluator.class);
        devTaskService = mock(ScriptDevTaskService.class);
        revisionService = mock(ScriptRevisionService.class);
        ScriptSourceService sourceService = mock(ScriptSourceService.class);

        pipeline = new ScriptDevelopmentPipeline(properties, generator, reviewer, staticAnalyzer,
                testRunner, testValidator, qualityEvaluator, devTaskService, revisionService, sourceService);

        when(generator.available()).thenReturn(true);
        when(devTaskService.getById(1L)).thenReturn(task("PRIVATE"));
        when(revisionService.create(any())).thenAnswer(invocation -> {
            ScriptRevision revision = invocation.getArgument(0);
            revision.setId(100L);
            return revision;
        });
        when(staticAnalyzer.analyze(anyString())).thenReturn(StaticAnalysisResult.pass());
        when(reviewer.review(anyString())).thenReturn(new ReviewVerdict(true, List.of(), "m"));
        when(testRunner.execute(anyString(), anyString(), anyString())).thenAnswer(invocation -> {
            String keyword = invocation.getArgument(2);
            return new TestExecution(true, Map.of("items",
                    List.of(Map.of("title", keyword, "url", "https://example.com/" + keyword))), null, 5L);
        });
        when(testValidator.validate(any(), any(), any())).thenReturn(TestReport.pass(1, 1));
        when(qualityEvaluator.evaluate(any(), any())).thenReturn(new QualityReport(true, 90, List.of("ok")));
    }

    private ScriptDevTask task(String visibility) {
        ScriptDevTask task = new ScriptDevTask();
        task.setId(1L);
        task.setOwnerUserId(9L);
        task.setKind("NEW");
        task.setTargetUrl("https://example.com");
        task.setVisibility(visibility);
        return task;
    }

    @Test
    @DisplayName("全链路通过：私有源进入 READY_TO_APPLY，任务成功")
    void should_succeed_private() {
        when(generator.generate(any())).thenReturn(new GeneratedScript(VALID_SCRIPT, "m", 1L));
        PipelineResult result = pipeline.run(1L);
        assertTrue(result.success());
        assertEquals(100L, result.revisionId());
        verify(revisionService).updateStatus(100L, ScriptRevisionStatusEnum.READY_TO_APPLY);
        verify(devTaskService).markSucceeded(1L);
    }

    @Test
    @DisplayName("公开源通过后进入 PENDING_ADMIN")
    void should_pend_admin_for_public() {
        when(devTaskService.getById(1L)).thenReturn(task("PUBLIC"));
        when(generator.generate(any())).thenReturn(new GeneratedScript(VALID_SCRIPT, "m", 1L));
        pipeline.run(1L);
        verify(revisionService).updateStatus(100L, ScriptRevisionStatusEnum.PENDING_ADMIN);
    }

    @Test
    @DisplayName("静态扫描失败后带反馈修订，第二轮通过")
    void should_revise_after_static_failure() {
        when(staticAnalyzer.analyze(anyString()))
                .thenReturn(StaticAnalysisResult.fail(List.of("bad")))
                .thenReturn(StaticAnalysisResult.pass());
        when(generator.generate(any())).thenReturn(new GeneratedScript(VALID_SCRIPT, "m", 1L));
        PipelineResult result = pipeline.run(1L);
        assertTrue(result.success());
        verify(generator, times(2)).generate(any());
    }

    @Test
    @DisplayName("轮次耗尽仍失败：任务标记失败")
    void should_fail_after_max_rounds() {
        properties.setDevMaxRounds(2);
        when(staticAnalyzer.analyze(anyString())).thenReturn(StaticAnalysisResult.fail(List.of("bad")));
        when(generator.generate(any())).thenReturn(new GeneratedScript(VALID_SCRIPT, "m", 1L));
        PipelineResult result = pipeline.run(1L);
        assertFalse(result.success());
        verify(devTaskService).markFailed(eq(1L), anyString());
    }

    @Test
    @DisplayName("生成模型不可用：快速失败")
    void should_fail_when_generator_unavailable() {
        when(generator.available()).thenReturn(false);
        PipelineResult result = pipeline.run(1L);
        assertFalse(result.success());
        verify(devTaskService).markFailed(1L, "生成模型不可用");
    }

    @Test
    @DisplayName("任务已取消：不再启动生成，直接返回取消")
    void should_stop_when_canceled() {
        ScriptDevTask canceled = task("PRIVATE");
        canceled.setStatus(ScriptDevTaskStatusEnum.CANCELED.getValue());
        when(devTaskService.getById(1L)).thenReturn(canceled);
        PipelineResult result = pipeline.run(1L);
        assertFalse(result.success());
        verify(generator, times(0)).generate(any());
        verify(devTaskService, times(0)).markSucceeded(1L);
    }

    @Test
    @DisplayName("脚本声明 testKeywords：优先使用站点适配关键词做沙箱校验")
    void should_use_meta_test_keywords() {
        String script = """
                /* nexus-script
                {"name":"demo","searchType":"illustration","displayName":"示例","requiresAuth":false,
                 "allowedHosts":["example.com"],"testKeywords":["alpha","beta"]}
                */
                function search(keyword, page, opts) {
                  return { items: [{ title: keyword, url: 'https://example.com/' + keyword }] };
                }
                """;
        when(generator.generate(any())).thenReturn(new GeneratedScript(script, "m", 1L));
        pipeline.run(1L);
        verify(testRunner).execute(anyString(), anyString(), eq("alpha"));
        verify(testRunner).execute(anyString(), anyString(), eq("beta"));
    }
}
