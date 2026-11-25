package com.elaina.search.script.doctor.pipeline.engine;

import com.elaina.search.model.enums.ScriptRevisionStepStatusEnum;
import com.elaina.search.script.doctor.pipeline.PipelineContext;
import com.elaina.search.script.doctor.pipeline.PipelineStep;
import com.elaina.search.script.doctor.pipeline.StepOutcome;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 单个步骤的统一执行外壳：阶段推进、时间线事件、计时、异常与步骤结果落库。
 *
 * 业务失败不在这里吞掉：步骤抛出的运行时异常继续向上抛，
 * 由任务运行器兜底标记失败，和重构前的行为一致。
 *
 * @author elaina
 */
@Component
@RequiredArgsConstructor
public class StepExecutor {

    private final PipelineRecorder recorder;

    /**
     * @param firstExecutedStep 本轮第一个真正执行的步骤；第一个步骤负责把任务从 QUEUED 推进到 RUNNING
     */
    public StepOutcome execute(PipelineContext context, PipelineStep step, boolean firstExecutedStep) {
        long taskId = context.getTask().getId();
        int roundNo = context.getRoundNo();

        if (firstExecutedStep) {
            recorder.markRunning(taskId, step.id(), roundNo);
        } else {
            recorder.updateStage(taskId, step.id(), roundNo);
        }

        // 生成步骤执行前还没有修订行，无法先写 RUNNING 事件，由它自己创建修订后补写
        long revisionId = context.getRevisionId();
        long startedAt = System.currentTimeMillis();
        long eventId = 0L;
        if (revisionId > 0) {
            recorder.beginStep(revisionId, roundNo, step.id(), step.displayName());
            eventId = recorder.beginEvent(revisionId, roundNo, step.id(), step.runningSummary(context));
        }

        StepOutcome outcome = step.execute(context);

        long durationMs = System.currentTimeMillis() - startedAt;
        long finishedRevisionId = context.getRevisionId();
        if (finishedRevisionId > 0) {
            recorder.finishStep(finishedRevisionId, roundNo, step.id(), step.displayName(),
                    stepStatus(outcome), outcome.summary(), outcome.detailJson(), durationMs);
            if (eventId > 0) {
                recorder.finishEvent(eventId, finishedRevisionId, roundNo, step.id(),
                        outcome.eventStatus(), outcome.summary(), outcome.detailJson(), durationMs);
            } else if (!step.managesOwnEvent()) {
                recorder.appendEvent(finishedRevisionId, roundNo, step.id(),
                        outcome.eventStatus(), outcome.summary(), null, durationMs,
                        outcome.detailJson());
            }
        }
        return outcome;
    }

    /**
     * 步骤整体状态：业务结果（SAFE / LOW 等）只进事件，步骤表用统一的通过/跳过/失败
     */
    private String stepStatus(StepOutcome outcome) {
        if (outcome instanceof StepOutcome.Pass || outcome instanceof StepOutcome.Branch) {
            return ScriptRevisionStepStatusEnum.PASS.getValue();
        }
        if (outcome instanceof StepOutcome.Skip) {
            return ScriptRevisionStepStatusEnum.SKIP.getValue();
        }
        if (outcome instanceof StepOutcome.Aborted) {
            return ScriptRevisionStepStatusEnum.ABORTED.getValue();
        }
        return ScriptRevisionStepStatusEnum.FAIL.getValue();
    }
}
