package com.elaina.search.script.doctor.pipeline.step;

import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.script.analyze.ScriptStaticAnalyzer;
import com.elaina.search.script.analyze.StaticAnalysisResult;
import com.elaina.search.script.doctor.pipeline.FailureCause;
import com.elaina.search.script.doctor.pipeline.PipelineContext;
import com.elaina.search.script.doctor.pipeline.engine.PipelineRecorder;
import com.elaina.search.script.doctor.pipeline.graph.ScriptPipelineNodeId;
import com.elaina.search.script.doctor.pipeline.PipelineStep;
import com.elaina.search.script.doctor.pipeline.StepOutcome;
import com.elaina.search.utils.text.JsonUtils;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 静态检查步骤：扫描脚本代码里的危险调用和契约问题。
 *
 * @author elaina
 */
@Component
@RequiredArgsConstructor
public class StaticCheckStep implements PipelineStep {

    private final ScriptStaticAnalyzer staticAnalyzer;

    private final PipelineRecorder recorder;

    @Override
    public String id() {
        return ScriptPipelineNodeId.STATIC.getName();
    }

    @Override
    public String displayName() {
        return "静态检查";
    }

    @Override
    public String runningSummary(PipelineContext context) {
        return "正在检查脚本代码";
    }

    @Override
    public StepOutcome execute(PipelineContext context) {
        StaticAnalysisResult result = staticAnalyzer.analyze(context.getGeneratedContent());
        String detailJson = JsonUtils.toJson(result);
        recorder.patchRevision(context.getRevisionId(), revision -> {
            revision.setStaticStatus(result.passed() ? "PASS" : "FAIL");
            revision.setStaticJson(detailJson);
        });

        String summary = result.passed()
                ? "代码检查通过"
                : "代码检查未通过：" + PipelineText.firstLine(result.violations());
        if (!result.passed()) {
            recorder.updateRevisionStatus(context.getRevisionId(), ScriptRevisionStatusEnum.STATIC_FAILED);
            return StepOutcome.fail(FailureCause.SCRIPT_DEFECT, "FAIL", summary, detailJson,
                    result.violations());
        }
        return StepOutcome.pass("PASS", summary, detailJson);
    }
}
