package com.elaina.search.script.doctor.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.script.doctor.pipeline.engine.PipelineRecorder;
import com.elaina.search.script.doctor.pipeline.engine.StepExecutor;
import com.elaina.search.script.doctor.pipeline.engine.WorkflowExecutor;
import com.elaina.search.script.doctor.pipeline.graph.EdgeEffect;
import com.elaina.search.script.doctor.pipeline.graph.WorkflowGraph;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 轮内工作流图执行测试：顺序、失败、跳过警告、分支跳转、取消，以及图构建期的校验。
 *
 * @author elaina
 */
class WorkflowExecutorTest {

    private PipelineRecorder recorder;

    private ScriptDevTask task;

    @BeforeEach
    void setUp() {
        recorder = mock(PipelineRecorder.class);
        task = new ScriptDevTask();
        task.setId(1L);
        task.setKind("NEW");
        task.setTargetUrl("https://example.com");
    }

    private PipelineContext context(boolean aborted) {
        return new PipelineContext(task, 1, 1, () -> aborted, "", null, List.of());
    }

    private PipelineStep step(String id, StepOutcome outcome) {
        return step(id, outcome, new AtomicInteger());
    }

    private PipelineStep step(String id, StepOutcome outcome, AtomicInteger executions) {
        return new PipelineStep() {

            @Override
            public String id() {
                return id;
            }

            @Override
            public String displayName() {
                return id;
            }

            @Override
            public String runningSummary(PipelineContext context) {
                return id;
            }

            @Override
            public StepOutcome execute(PipelineContext context) {
                executions.incrementAndGet();
                return outcome;
            }
        };
    }

    private WorkflowExecutor executor(WorkflowGraph graph) {
        return new WorkflowExecutor(new StepExecutor(recorder), graph);
    }

    @Test
    @DisplayName("顺序执行：沿通过边走到本轮结束")
    void should_execute_steps_in_order() {
        AtomicInteger firstExecutions = new AtomicInteger();
        AtomicInteger secondExecutions = new AtomicInteger();
        WorkflowGraph graph = WorkflowGraph.builder()
                .start("A")
                .add(step("A", StepOutcome.pass("PASS", "a", null), firstExecutions))
                .add(step("B", StepOutcome.pass("PASS", "b", null), secondExecutions))
                .edge("A", OutcomeKind.PASS).to("B")
                .edge("B", OutcomeKind.PASS).finishRound()
                .build();

        RoundResult result = executor(graph).execute(context(false));

        assertInstanceOf(RoundResult.Passed.class, result);
        assertEquals(1, firstExecutions.get());
        assertEquals(1, secondExecutions.get());
    }

    @Test
    @DisplayName("步骤失败：默认边结束本轮并携带反馈，后续步骤不执行")
    void should_stop_round_on_failure() {
        AtomicInteger secondExecutions = new AtomicInteger();
        WorkflowGraph graph = WorkflowGraph.builder()
                .start("A")
                .add(step("A", StepOutcome.fail(FailureCause.SCRIPT_DEFECT, "FAIL", "未通过", null,
                        List.of("原因"))))
                .add(step("B", StepOutcome.pass("PASS", "b", null), secondExecutions))
                .edge("A", OutcomeKind.PASS).to("B")
                .edge("B", OutcomeKind.PASS).finishRound()
                .defaultOn(OutcomeKind.FAIL).retryRound()
                .build();

        RoundResult result = executor(graph).execute(context(false));

        RoundResult.Failed failed = assertInstanceOf(RoundResult.Failed.class, result);
        assertEquals(List.of("原因"), failed.feedback());
        assertEquals("未通过", failed.summary());
        assertEquals(0, secondExecutions.get());
    }

    @Test
    @DisplayName("失败节点被记录：下一轮生成可以参考它")
    void should_record_failed_step_id() {
        PipelineContext context = context(false);
        WorkflowGraph graph = WorkflowGraph.builder()
                .start("A")
                .add(step("A", StepOutcome.fail(FailureCause.SCRIPT_DEFECT, "FAIL", "未通过", null,
                        List.of())))
                .edge("A", OutcomeKind.PASS).finishRound()
                .build();

        executor(graph).execute(context);

        assertEquals("A", context.getFailedStepId());
    }

    @Test
    @DisplayName("跳过并声明警告：继续执行，且只记第一条警告")
    void should_continue_with_warning_on_skip() {
        PipelineContext context = context(false);
        WorkflowGraph graph = WorkflowGraph.builder()
                .start("A")
                .add(step("A", StepOutcome.skip("SKIPPED", "分页未验证", null)))
                .add(step("B", StepOutcome.pass("PASS", "b", null)))
                .edge("A", OutcomeKind.PASS).to("B")
                // 跳过时仍然继续，但记一条警告
                .edge("A", OutcomeKind.SKIP).to("B").withEffect(EdgeEffect.warnOnce())
                .edge("B", OutcomeKind.PASS).finishRound()
                .build();

        RoundResult result = executor(graph).execute(context);

        assertInstanceOf(RoundResult.Passed.class, result);
        assertEquals("分页未验证", context.getWarningMessage());
    }

    @Test
    @DisplayName("未声明跳过去的节点：跟着通过边继续，不产生警告")
    void should_follow_pass_edge_on_skip_without_warning() {
        PipelineContext context = context(false);
        WorkflowGraph graph = WorkflowGraph.builder()
                .start("A")
                .add(step("A", StepOutcome.skip("SKIPPED", "没做", null)))
                .add(step("B", StepOutcome.pass("PASS", "b", null)))
                .edge("A", OutcomeKind.PASS).to("B")
                .edge("B", OutcomeKind.PASS).finishRound()
                .build();

        RoundResult result = executor(graph).execute(context);

        assertInstanceOf(RoundResult.Passed.class, result);
        assertNull(context.getWarningMessage());
    }

    @Test
    @DisplayName("分支跳转：跳过中间节点，从目标节点继续")
    void should_jump_to_branch_target() {
        AtomicInteger skippedExecutions = new AtomicInteger();
        AtomicInteger targetExecutions = new AtomicInteger();
        WorkflowGraph graph = WorkflowGraph.builder()
                .start("A")
                .add(step("A", StepOutcome.pass("PASS", "a", null)))
                .add(step("B", StepOutcome.branch("C", "跳过中间步骤")))
                .add(step("D", StepOutcome.pass("PASS", "d", null), skippedExecutions))
                .add(step("C", StepOutcome.pass("PASS", "c", null), targetExecutions))
                .edge("A", OutcomeKind.PASS).to("B")
                .edge("B", OutcomeKind.BRANCH).dynamicBranch()
                .edge("B", OutcomeKind.PASS).to("D")
                .edge("D", OutcomeKind.PASS).to("C")
                .edge("C", OutcomeKind.PASS).finishRound()
                .build();

        RoundResult result = executor(graph).execute(context(false));

        assertInstanceOf(RoundResult.Passed.class, result);
        assertEquals(0, skippedExecutions.get());
        assertEquals(1, targetExecutions.get());
    }

    @Test
    @DisplayName("分支目标不存在：直接终止，避免死循环")
    void should_fail_on_missing_branch_target() {
        WorkflowGraph graph = WorkflowGraph.builder()
                .start("A")
                .add(step("A", StepOutcome.branch("MISSING", "错误目标")))
                .edge("A", OutcomeKind.PASS).finishRound()
                .build();

        RoundResult result = executor(graph).execute(context(false));

        RoundResult.TerminalFailed failed = assertInstanceOf(RoundResult.TerminalFailed.class, result);
        assertTrue(failed.message().contains("MISSING"));
    }

    @Test
    @DisplayName("已取消：不执行任何步骤，直接返回 Aborted")
    void should_abort_before_running_steps() {
        AtomicInteger executions = new AtomicInteger();
        WorkflowGraph graph = WorkflowGraph.builder()
                .start("A")
                .add(step("A", StepOutcome.pass("PASS", "a", null), executions))
                .edge("A", OutcomeKind.PASS).finishRound()
                .build();

        RoundResult result = executor(graph).execute(context(true));

        assertInstanceOf(RoundResult.Aborted.class, result);
        assertEquals(0, executions.get());
    }

    @Test
    @DisplayName("条件不满足：不执行步骤，跟着通过边继续且不产生警告")
    void should_skip_step_when_condition_is_false() {
        AtomicInteger executions = new AtomicInteger();
        WorkflowGraph graph = WorkflowGraph.builder()
                .start("A")
                .add(step("A", StepOutcome.pass("PASS", "a", null), executions), context -> false)
                .add(step("B", StepOutcome.pass("PASS", "b", null)))
                .edge("A", OutcomeKind.PASS).to("B")
                .edge("B", OutcomeKind.PASS).finishRound()
                .build();

        RoundResult result = executor(graph).execute(context(false));

        assertInstanceOf(RoundResult.Passed.class, result);
        assertEquals(0, executions.get());
        assertFalse(result instanceof RoundResult.Failed);
    }

    @Test
    @DisplayName("源站不可用：按归因终止任务，并记录失败节点")
    void should_fail_task_on_source_unavailable() {
        PipelineContext context = context(false);
        WorkflowGraph graph = WorkflowGraph.builder()
                .start("A")
                .add(step("A", StepOutcome.fail(FailureCause.SOURCE_UNAVAILABLE, "FAIL",
                        "源站 503", null, List.of())))
                .edge("A", OutcomeKind.PASS).finishRound()
                .defaultOn(OutcomeKind.FAIL, FailureCause.SOURCE_UNAVAILABLE).failTask()
                .build();

        RoundResult result = executor(graph).execute(context);

        assertInstanceOf(RoundResult.TerminalFailed.class, result);
        assertEquals("A", context.getFailedStepId());
        assertEquals(FailureCause.SOURCE_UNAVAILABLE, context.getFailureCause());
    }

    @Test
    @DisplayName("模型输出不合法：当前节点重试一次后通过")
    void should_retry_current_step_before_failing() {
        AtomicInteger executions = new AtomicInteger();
        PipelineStep flaky = new PipelineStep() {

            @Override
            public String id() {
                return "A";
            }

            @Override
            public String displayName() {
                return "A";
            }

            @Override
            public String runningSummary(PipelineContext context) {
                return "A";
            }

            @Override
            public StepOutcome execute(PipelineContext context) {
                if (executions.incrementAndGet() == 1) {
                    return StepOutcome.fail(FailureCause.MODEL_OUTPUT_INVALID, "FAIL",
                            "输出不合法", null, List.of());
                }
                return StepOutcome.pass("PASS", "ok", null);
            }
        };
        WorkflowGraph graph = WorkflowGraph.builder()
                .start("A")
                .add(flaky)
                .edge("A", OutcomeKind.PASS).finishRound()
                .defaultOn(OutcomeKind.FAIL, FailureCause.MODEL_OUTPUT_INVALID).retryStep(2)
                .build();

        RoundResult result = executor(graph).execute(context(false));

        assertInstanceOf(RoundResult.Passed.class, result);
        assertEquals(2, executions.get());
    }

    @Test
    @DisplayName("模型输出连续不合法：达到重试上限后终止并保留归因")
    void should_fail_after_retry_limit() {
        AtomicInteger executions = new AtomicInteger();
        PipelineContext context = context(false);
        WorkflowGraph graph = WorkflowGraph.builder()
                .start("A")
                .add(step("A", StepOutcome.fail(FailureCause.MODEL_OUTPUT_INVALID, "FAIL",
                        "输出不合法", null, List.of()), executions))
                .edge("A", OutcomeKind.PASS).finishRound()
                .defaultOn(OutcomeKind.FAIL, FailureCause.MODEL_OUTPUT_INVALID).retryStep(2)
                .build();

        RoundResult result = executor(graph).execute(context);

        assertInstanceOf(RoundResult.TerminalFailed.class, result);
        assertEquals(2, executions.get());
        assertEquals(FailureCause.MODEL_OUTPUT_INVALID, context.getFailureCause());
    }

    @Test
    @DisplayName("构建期校验：节点缺少通过边直接报错")
    void should_reject_node_without_pass_edge() {
        WorkflowGraph.Builder builder = WorkflowGraph.builder()
                .start("A")
                .add(step("A", StepOutcome.pass("PASS", "a", null)));

        IllegalStateException error = assertThrows(IllegalStateException.class, builder::build);
        assertTrue(error.getMessage().contains("PASS"));
    }

    @Test
    @DisplayName("构建期校验：成环直接报错")
    void should_reject_cycle() {
        WorkflowGraph.Builder builder = WorkflowGraph.builder()
                .start("A")
                .add(step("A", StepOutcome.pass("PASS", "a", null)))
                .add(step("B", StepOutcome.pass("PASS", "b", null)))
                .edge("A", OutcomeKind.PASS).to("B")
                .edge("B", OutcomeKind.PASS).to("A");

        IllegalStateException error = assertThrows(IllegalStateException.class, builder::build);
        assertTrue(error.getMessage().contains("存在环"));
    }

    @Test
    @DisplayName("构建期校验：边指向不存在的节点直接报错")
    void should_reject_missing_target_node() {
        WorkflowGraph.Builder builder = WorkflowGraph.builder()
                .start("A")
                .add(step("A", StepOutcome.pass("PASS", "a", null)))
                .edge("A", OutcomeKind.PASS).to("NOPE");

        IllegalStateException error = assertThrows(IllegalStateException.class, builder::build);
        assertTrue(error.getMessage().contains("NOPE"));
    }

    @Test
    @DisplayName("构建期校验：起点必须存在")
    void should_reject_unknown_start() {
        WorkflowGraph.Builder builder = WorkflowGraph.builder()
                .start("NOPE")
                .add(step("A", StepOutcome.pass("PASS", "a", null)))
                .edge("A", OutcomeKind.PASS).finishRound();

        assertThrows(IllegalStateException.class, builder::build);
    }
}
