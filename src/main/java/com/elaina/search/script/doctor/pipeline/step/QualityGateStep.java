package com.elaina.search.script.doctor.pipeline.step;

import java.util.List;

import com.elaina.search.model.enums.ScriptRevisionStatusEnum;import com.elaina.search.script.doctor.pipeline.FailureCause;
import com.elaina.search.script.doctor.pipeline.PipelineContext;
import com.elaina.search.script.doctor.pipeline.engine.PipelineRecorder;
import com.elaina.search.script.doctor.pipeline.graph.ScriptPipelineNodeId;
import com.elaina.search.script.doctor.pipeline.PipelineStep;
import com.elaina.search.script.doctor.pipeline.StepOutcome;
import com.elaina.search.script.quality.QualityEvaluator;
import com.elaina.search.script.quality.QualityReport;
import com.elaina.search.utils.text.JsonUtils;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 内容质量步骤：检查搜到的条目是否有标题、封面、链接等可用信息。
 *
 * 通过只代表“内容像样”，不代表站点长期可用；健康度由后续真实搜索反馈。
 *
 * @author elaina
 */
@Component
@RequiredArgsConstructor
public class QualityGateStep implements PipelineStep {

    private final QualityEvaluator qualityEvaluator;

    private final PipelineRecorder recorder;

    @Override
    public String id() {
        return ScriptPipelineNodeId.QUALITY.getName();
    }

    @Override
    public String displayName() {
        return "内容质量";
    }

    @Override
    public String runningSummary(PipelineContext context) {
        return "正在检查内容质量";
    }

    @Override
    public StepOutcome execute(PipelineContext context) {
        if (context.getEffectiveExecution() == null) {
            // 前置步骤没留下实测结果时不能静默 NPE：按内部错误终止，时间线能看到明确原因
            return StepOutcome.fail(FailureCause.INTERNAL_ERROR, "FAIL",
                    "没有可评估的实测结果，内容质量无法检查", null, List.of());
        }
        QualityReport report = qualityEvaluator.evaluate(
                context.getMeta(), context.getEffectiveExecution().result());
        String detailJson = JsonUtils.toJson(report);
        recorder.patchRevision(context.getRevisionId(), revision -> {
            revision.setQualityStatus(report.passed() ? "PASS" : "LOW");
            revision.setQualityJson(detailJson);
        });

        String summary = report.passed()
                ? (context.isPaginationSkipped()
                ? "内容质量通过；脚本可启用，分页未验证"
                : "内容质量通过；脚本可启用")
                : "内容质量未通过：" + PipelineText.firstLine(report.reasons());
        if (!report.passed()) {
            recorder.updateRevisionStatus(context.getRevisionId(), ScriptRevisionStatusEnum.QUALITY_FAILED);
            return StepOutcome.fail(FailureCause.SCRIPT_DEFECT, "LOW", summary, detailJson,
                    report.reasons());
        }
        return StepOutcome.pass("PASS", summary, detailJson);
    }
}
