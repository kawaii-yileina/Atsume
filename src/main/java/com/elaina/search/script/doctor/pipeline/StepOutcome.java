package com.elaina.search.script.doctor.pipeline;

import com.elaina.search.script.doctor.pipeline.graph.WorkflowGraph;

import java.util.List;

/**
 * 一个工作流步骤的执行结果。
 *
 * 步骤只表达“发生了什么”，不决定“下一步去哪”：
 * 下一步由 {@link WorkflowGraph} 里声明的边决定，失败后是重新生成还是终止，
 * 也由配置里的边声明，而不是写死在步骤里。
 *
 * 每个实现都会给出一个 {@link OutcomeKind}，引擎拿它去查边；
 * 这样引擎不需要认识具体的实现类，新增结果类型也不用改引擎。
 *
 * @author elaina
 */
public sealed interface StepOutcome {

    /**
     * 结果种类，工作流图用它选边
     */
    OutcomeKind kind();

    /**
     * 写入时间线事件的状态，例如 PASS / FAIL / SAFE / UNSAFE / LOW / SKIPPED
     */
    String eventStatus();

    /**
     * 一句话结论，供任务时间线直接展示
     */
    String summary();

    /**
     * 详细报告 JSON，供展开查看和后续步骤引用
     */
    String detailJson();

    /**
     * 失败时交给下一轮生成的改进意见；非失败结果返回空列表
     */
    default List<String> feedback() {
        return List.of();
    }

    /**
     * 跳转类结果的目标节点；非跳转结果返回 null
     */
    default String branchTargetId() {
        return null;
    }

    static Pass pass(String eventStatus, String summary, String detailJson) {
        return new Pass(eventStatus, summary, detailJson);
    }

    static Skip skip(String eventStatus, String summary, String detailJson) {
        return new Skip(eventStatus, summary, detailJson);
    }

    /**
     * @param cause 失败归因，工作流图据此决定重写、重试还是终止
     */
    static Fail fail(FailureCause cause, String eventStatus, String summary,
                     String detailJson, List<String> feedback) {
        return new Fail(cause, eventStatus, summary, detailJson,
                feedback == null ? List.of() : List.copyOf(feedback));
    }

    static Branch branch(String targetStepId, String summary) {
        return new Branch(targetStepId, summary);
    }

    static TerminalFail terminalFail(String summary) {
        return new TerminalFail(summary);
    }

    static Aborted aborted(String summary) {
        return new Aborted(summary);
    }

    /**
     * 节点的前置条件不满足时由引擎生成，不经过步骤自身逻辑。
     * 这不是“跳过”，所以时间线里不会出现这一步的记录。
     */
    static NotApplicable notApplicable(String stepId) {
        return new NotApplicable(stepId);
    }

    /**
     * 步骤通过，继续按边往下走
     */
    record Pass(String eventStatus, String summary, String detailJson) implements StepOutcome {

        @Override
        public OutcomeKind kind() {
            return OutcomeKind.PASS;
        }
    }

    /**
     * 步骤跳过（例如分页无法验证），是否记警告由配置的边效果决定
     */
    record Skip(String eventStatus, String summary, String detailJson) implements StepOutcome {

        @Override
        public OutcomeKind kind() {
            return OutcomeKind.SKIP;
        }
    }

    /**
     * 步骤未通过，带着归因和反馈按边决定去向
     */
    record Fail(FailureCause cause, String eventStatus, String summary, String detailJson,
                List<String> feedback) implements StepOutcome {

        public Fail {
            if (cause == null) {
                throw new IllegalArgumentException("步骤失败必须给出归因");
            }
            feedback = feedback == null ? List.of() : List.copyOf(feedback);
        }

        @Override
        public OutcomeKind kind() {
            return OutcomeKind.FAIL;
        }
    }

    /**
     * 任务内分支：跳到指定节点继续执行。
     * 默认边就是“按分支目标走”，所以默认计划里用不到它。
     */
    record Branch(String targetStepId, String summary) implements StepOutcome {

        @Override
        public OutcomeKind kind() {
            return OutcomeKind.BRANCH;
        }

        @Override
        public String eventStatus() {
            return "BRANCH";
        }

        @Override
        public String detailJson() {
            return null;
        }

        @Override
        public String branchTargetId() {
            return targetStepId;
        }
    }

    /**
     * 无法通过重试恢复的失败（例如生成模型不可用），直接结束任务
     */
    record TerminalFail(String summary) implements StepOutcome {

        @Override
        public OutcomeKind kind() {
            return OutcomeKind.TERMINAL_FAIL;
        }

        @Override
        public String eventStatus() {
            return "FAIL";
        }

        @Override
        public String detailJson() {
            return null;
        }
    }

    /**
     * 用户取消或运行代次失效，任务状态保持取消
     */
    record Aborted(String summary) implements StepOutcome {

        @Override
        public OutcomeKind kind() {
            return OutcomeKind.ABORTED;
        }

        @Override
        public String eventStatus() {
            return "ABORTED";
        }

        @Override
        public String detailJson() {
            return null;
        }
    }

    /**
     * 前置条件不满足，步骤没有执行
     */
    record NotApplicable(String stepId) implements StepOutcome {

        @Override
        public OutcomeKind kind() {
            return OutcomeKind.NOT_APPLICABLE;
        }

        @Override
        public String eventStatus() {
            return "SKIPPED";
        }

        @Override
        public String summary() {
            return "步骤 " + stepId + " 的前置条件不满足，未执行";
        }

        @Override
        public String detailJson() {
            return null;
        }
    }
}
