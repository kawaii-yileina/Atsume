package com.elaina.search.script.doctor.pipeline.step;

import java.util.List;
import java.util.Map;

import com.elaina.search.ai.runtime.usage.TaskTokenBudget;
import com.elaina.search.ai.runtime.usage.TaskTokenBudgetRegistry;
import com.elaina.search.ai.runtime.usage.TokenBudgetExceededException;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.script.doctor.pipeline.FailureCause;
import com.elaina.search.script.doctor.pipeline.PipelineContext;
import com.elaina.search.script.doctor.pipeline.engine.PipelineRecorder;
import com.elaina.search.script.doctor.pipeline.graph.ScriptPipelineNodeId;
import com.elaina.search.script.doctor.pipeline.PipelineStep;
import com.elaina.search.script.doctor.pipeline.StepOutcome;
import com.elaina.search.script.doctor.review.ReviewVerdict;
import com.elaina.search.script.doctor.review.ScriptReviewException;
import com.elaina.search.script.doctor.review.ScriptReviewer;
import com.elaina.search.utils.text.JsonUtils;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * AI 安全审核步骤：确认脚本没有越权、外传或绕过安全约束的意图。
 *
 * 审核器自身异常不当作“脚本不安全”之外的结论，仍按未通过处理并给出原因，
 * 避免把基础设施故障误判成脚本有问题却不说明。
 *
 * @author elaina
 */
@Component
@RequiredArgsConstructor
public class AiReviewStep implements PipelineStep {

    private final ScriptReviewer reviewer;

    private final PipelineRecorder recorder;

    private final TaskTokenBudgetRegistry tokenBudgetRegistry;

    @Override
    public String id() {
        return ScriptPipelineNodeId.AI_REVIEW.getName();
    }

    @Override
    public String displayName() {
        return "安全审核";
    }

    @Override
    public String runningSummary(PipelineContext context) {
        return "正在进行安全审核";
    }

    @Override
    public StepOutcome execute(PipelineContext context) {
        ReviewVerdict verdict;
        TaskTokenBudget budget = tokenBudgetRegistry.current(context.getTask().getId());
        try {
            // 第一次用完整提示词；输出不合法后的重试改用紧凑提示词
            verdict = reviewer.review(context.getGeneratedContent(),
                    context.currentAttempt() > 1, budget);
        } catch (TokenBudgetExceededException e) {
            return StepOutcome.fail(FailureCause.BUDGET_EXCEEDED, "FAIL", e.getMessage(),
                    null, List.of(e.getMessage()));
        } catch (ScriptReviewException e) {
            return reviewFailure(context, e);
        }
        String detailJson = JsonUtils.toJson(verdict);
        ReviewVerdict finalVerdict = verdict;
        recorder.patchRevision(context.getRevisionId(), revision -> {
            revision.setAiReviewStatus(finalVerdict.safe() ? "SAFE" : "UNSAFE");
            revision.setAiReviewJson(detailJson);
        });

        String summary = verdict.safe()
                ? "安全审核通过"
                : "安全审核未通过：" + PipelineText.firstLine(verdict.reasons());
        if (!verdict.safe()) {
            recorder.updateRevisionStatus(context.getRevisionId(), ScriptRevisionStatusEnum.AI_REJECTED);
            return StepOutcome.fail(FailureCause.SCRIPT_DEFECT, "UNSAFE", summary, detailJson,
                    verdict.reasons());
        }
        return StepOutcome.pass("SAFE", summary, detailJson);
    }

    /**
     * 审核过程失败：只记录原因和归因，不改修订状态，也不判定脚本不安全
     */
    private StepOutcome reviewFailure(PipelineContext context, ScriptReviewException error) {
        FailureCause cause = error.getCauseType();
        String message = cause.displayName() + "：" + error.getMessage();
        String detailJson = JsonUtils.toJson(Map.of(
                "cause", cause.name(),
                "message", error.getMessage()));
        recorder.patchRevision(context.getRevisionId(), revision ->
                revision.setAiReviewJson(detailJson));
        return StepOutcome.fail(cause, cause.name(), message, detailJson, List.of(message));
    }
}
