package com.elaina.search.script.doctor.pipeline.engine;

import java.util.List;

import com.elaina.search.model.enums.ScriptRevisionStepStatusEnum;
import com.elaina.search.script.doctor.pipeline.FailureCause;
import com.elaina.search.script.doctor.pipeline.PipelineContext;
import com.elaina.search.script.doctor.pipeline.PipelineStep;
import com.elaina.search.script.doctor.pipeline.StepOutcome;

import org.apache.commons.lang3.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 单个步骤的统一执行外壳：阶段推进、时间线事件、计时、异常与步骤结果落库。
 *
 * 步骤抛出的运行时异常在这里统一转成 {@link FailureCause#INTERNAL_ERROR}，
 * 交给工作流图按配置重试或终止；不能直接向上抛，否则任务会绕过边的策略。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class StepExecutor {

    private final PipelineRecorder recorder;

    /**
     * @param firstExecutedStep 本轮第一个真正执行的步骤；第一个步骤负责把任务从 QUEUED 推进到 RUNNING
     */
    public StepOutcome execute(PipelineContext context, PipelineStep step, boolean firstExecutedStep) {
        long taskId = context.getTask().getId();
        int roundNo = context.getRoundNo();
        // 记录本次运行中该节点的第几次执行，供原地重试和审核提示词切换使用
        context.beginStepAttempt(step.id());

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

        StepOutcome outcome;
        try {
            outcome = step.execute(context);
        } catch (RuntimeException e) {
            // 未预期异常统一归内部错误：工作流可以按配置重试当前节点，仍失败再终止
            log.error("工作流步骤执行异常, taskId={}, step={}, round={}",
                    taskId, step.id(), roundNo, e);
            String message = "内部错误：" + StringUtils.defaultIfBlank(e.getMessage(), "未知异常");
            outcome = StepOutcome.fail(FailureCause.INTERNAL_ERROR, "ERROR", message,
                    null, List.of(message));
        }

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
