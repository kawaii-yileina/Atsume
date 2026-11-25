package com.elaina.search.script.doctor.pipeline.step;

import java.util.List;

import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.script.doctor.pipeline.PipelineContext;
import com.elaina.search.script.doctor.pipeline.engine.PipelineRecorder;
import com.elaina.search.script.doctor.pipeline.graph.ScriptPipelineNodeId;
import com.elaina.search.script.doctor.pipeline.PipelineStep;
import com.elaina.search.script.doctor.pipeline.PipelineText;
import com.elaina.search.script.doctor.pipeline.StepOutcome;
import com.elaina.search.script.doctor.review.ReviewVerdict;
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
        try {
            verdict = reviewer.review(context.getGeneratedContent());
        } catch (RuntimeException e) {
            verdict = new ReviewVerdict(false, List.of("审核执行失败: " + e.getMessage()), null);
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
            return StepOutcome.fail("UNSAFE", summary, detailJson, verdict.reasons());
        }
        return StepOutcome.pass("SAFE", summary, detailJson);
    }
}
