package com.elaina.search.script.doctor.pipeline.step;

import java.util.List;

import com.elaina.search.ai.runtime.usage.TokenBudgetExceededException;
import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.enums.ScriptDevKindEnum;
import com.elaina.search.model.enums.ScriptRevisionEventTypeEnum;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.script.doctor.generate.GeneratedScript;
import com.elaina.search.script.doctor.generate.ScriptGenerationRequest;
import com.elaina.search.script.doctor.generate.ScriptGenerator;
import com.elaina.search.script.doctor.pipeline.FailureCause;
import com.elaina.search.script.doctor.pipeline.PipelineContext;
import com.elaina.search.script.doctor.pipeline.engine.PipelineRecorder;
import com.elaina.search.script.doctor.pipeline.graph.ScriptPipelineNodeId;
import com.elaina.search.script.doctor.pipeline.PipelineStep;
import com.elaina.search.script.doctor.pipeline.StepOutcome;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.model.ScriptMetaParser;
import com.elaina.search.utils.text.JsonUtils;

import org.apache.commons.lang3.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 生成步骤：调用模型生成或修订脚本，创建本轮修订记录。
 *
 * 生成失败通常是模型侧问题，重试同一轮没有意义，直接按不可恢复失败结束任务。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class GenerateStep implements PipelineStep {

    private final ScriptGenerator generator;

    private final PipelineRecorder recorder;

    @Override
    public String id() {
        return ScriptPipelineNodeId.GENERATE.getName();
    }

    @Override
    public String displayName() {
        return "生成脚本";
    }

    @Override
    public String runningSummary(PipelineContext context) {
        return "正在生成脚本";
    }

    @Override
    public boolean managesOwnEvent() {
        return true;
    }

    @Override
    public StepOutcome execute(PipelineContext context) {
        ScriptDevTask task = context.getTask();
        GeneratedScript generated;
        try {
            generated = generator.generate(new ScriptGenerationRequest(
                    context.getForcedScriptName(),
                    ScriptDevKindEnum.getEnumByValue(task.getKind()),
                    task.getTargetUrl(),
                    task.getRequirement(),
                    context.getPreviousContent(),
                    context.getFeedback(),
                    task.getId(),
                    context.getSiteProfile()));
        } catch (TokenBudgetExceededException e) {
            log.warn("script generate token budget exceeded, taskId={}, round={}, reason={}",
                    task.getId(), context.getRoundNo(), e.getMessage());
            return StepOutcome.fail(FailureCause.BUDGET_EXCEEDED, "FAIL", e.getMessage(),
                    null, List.of(e.getMessage()));
        } catch (RuntimeException e) {
            log.warn("script generate failed, taskId={}, round={}, reason={}",
                    task.getId(), context.getRoundNo(), e.getMessage());
            return StepOutcome.terminalFail("生成失败: " + e.getMessage());
        }

        ScriptMeta meta = ScriptMetaParser.parse(generated.content());
        String scriptName = StringUtils.isNotBlank(context.getForcedScriptName())
                ? context.getForcedScriptName()
                : (meta != null && StringUtils.isNotBlank(meta.getName()) ? meta.getName() : "");

        ScriptRevision revision = new ScriptRevision();
        revision.setTaskId(task.getId());
        revision.setScriptName(scriptName);
        revision.setKind(task.getKind());
        revision.setContent(generated.content());
        revision.setMetaJson(meta == null ? null : JsonUtils.toJson(meta));
        revision.setRoundNo(context.getRoundNo());
        revision.setStatus(ScriptRevisionStatusEnum.DRAFT.getValue());
        recorder.createRevision(revision);
        recorder.supersedePrevious(task.getId(), revision.getId());
        recorder.appendEvent(revision.getId(), context.getRoundNo(),
                ScriptRevisionEventTypeEnum.GENERATE, "PASS", "生成脚本",
                generated.model(), generated.durationMs(), null, generated.usage());

        context.setRevisionId(revision.getId());
        context.setScriptName(scriptName);
        context.setGeneratedContent(generated.content());
        context.setMeta(meta);
        // 探查只做一次：把画像带回编排器，下一轮修复直接复用
        context.setSiteProfile(generated.siteProfile());
        return StepOutcome.pass("PASS", "生成脚本", null);
    }
}
