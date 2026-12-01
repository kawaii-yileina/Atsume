package com.elaina.search.script.doctor.pipeline;

import com.elaina.search.script.doctor.pipeline.engine.PipelineRecorder;
import com.elaina.search.script.doctor.pipeline.engine.StepExecutor;

/**
 * 工作流中的一个业务步骤。
 *
 * 约定：
 * - 只做本步骤的业务判断，不关心失败后是否重新生成；
 * - 不写任务阶段和步骤事件，这些由 {@link StepExecutor} 统一处理；
 * - 需要落库的修订字段通过 {@link PipelineRecorder} 以短事务写入。
 *
 * @author elaina
 */
public interface PipelineStep {

    /**
     * 稳定标识，落库到 script_revision_step.step_id 和事件类型
     */
    String id();

    /**
     * 展示名，落库时做快照，避免以后改名影响历史记录
     */
    String displayName();

    /**
     * 步骤执行中的一句话说明，写入 RUNNING 事件
     */
    String runningSummary(PipelineContext context);

    /**
     * 执行步骤
     */
    StepOutcome execute(PipelineContext context);

    /**
     * 步骤是否自己写时间线事件。
     *
     * 生成步骤在执行前还没有修订记录，无法先写 RUNNING 事件，
     * 因此由它创建修订后自行写生成事件；其余步骤统一由 StepExecutor 处理。
     */
    default boolean managesOwnEvent() {
        return false;
    }
}
