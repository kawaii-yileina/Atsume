package com.elaina.search.script.doctor;

import java.util.List;
import java.util.function.Consumer;

import com.elaina.search.config.ScriptProperties;
import com.elaina.search.model.entity.ScriptDevTask;
import com.elaina.search.model.entity.ScriptRevision;
import com.elaina.search.model.entity.ScriptRevisionEvent;
import com.elaina.search.model.entity.ScriptSource;
import com.elaina.search.model.enums.ScriptDevKindEnum;
import com.elaina.search.model.enums.ScriptRevisionEventTypeEnum;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.model.enums.ScriptVisibilityEnum;
import com.elaina.search.script.ScriptMeta;
import com.elaina.search.script.ScriptMetaParser;
import com.elaina.search.script.ScriptStaticAnalyzer;
import com.elaina.search.script.ScriptTestRunner;
import com.elaina.search.script.ScriptTestValidator;
import com.elaina.search.script.StaticAnalysisResult;
import com.elaina.search.script.TestExecution;
import com.elaina.search.script.TestReport;
import com.elaina.search.script.quality.QualityEvaluator;
import com.elaina.search.script.quality.QualityReport;
import com.elaina.search.service.ScriptDevTaskService;
import com.elaina.search.service.ScriptRevisionService;
import com.elaina.search.service.ScriptSourceService;
import com.elaina.search.utils.JsonUtils;

import cn.hutool.core.util.StrUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 脚本开发流水线编排器（A4.1 §9.5 状态机）
 * <pre>
 * GENERATE → STATIC → AI_REVIEW → TEST(双关键词) → QUALITY → READY_TO_APPLY / PENDING_ADMIN
 * 任一环节失败 → 记录反馈进入下一轮 REVISE，轮次上限 MAX_ROUNDS
 * </pre>
 * <p>只依赖接口（生成器/审核器/分析器/测试器/评估器/服务），便于单测与替换。</p>
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class ScriptDevelopmentPipeline {

    private static final String ACTOR_SYSTEM = "SYSTEM";

    private final ScriptProperties properties;

    private final ScriptGenerator generator;

    private final ScriptReviewer reviewer;

    private final ScriptStaticAnalyzer staticAnalyzer;

    private final ScriptTestRunner testRunner;

    private final ScriptTestValidator testValidator;

    private final QualityEvaluator qualityEvaluator;

    private final ScriptDevTaskService devTaskService;

    private final ScriptRevisionService revisionService;

    private final ScriptSourceService sourceService;

    /**
     * 同步执行整个流水线（由异步任务运行器调用）
     */
    public PipelineResult run(long taskId) {
        ScriptDevTask task = devTaskService.getById(taskId);
        if (task == null) {
            return new PipelineResult(false, null, "任务不存在");
        }
        if (!generator.available()) {
            devTaskService.markFailed(taskId, "生成模型不可用");
            return new PipelineResult(false, null, "生成模型不可用");
        }
        int maxRounds = Math.max(properties.getDevMaxRounds(), 1);
        String[] keywords = resolveKeywords();

        String previousContent = null;
        List<String> feedback = List.of();
        Long lastRevisionId = null;

        for (int round = 1; round <= maxRounds; round++) {
            devTaskService.markRunning(taskId, "GENERATE", round);

            // ---------- GENERATE ----------
            GeneratedScript generated;
            try {
                generated = generator.generate(new ScriptGenerationRequest(
                        resolveNameHint(task), ScriptDevKindEnum.getEnumByValue(task.getKind()),
                        task.getTargetUrl(), task.getRequirement(), previousContent, feedback));
            } catch (RuntimeException e) {
                log.warn("script generate failed, taskId={}, round={}, reason={}", taskId, round, e.getMessage());
                devTaskService.markFailed(taskId, "生成失败: " + e.getMessage());
                return new PipelineResult(false, lastRevisionId, "生成失败: " + e.getMessage());
            }
            ScriptMeta meta = ScriptMetaParser.parse(generated.content());
            String scriptName = meta != null && StrUtil.isNotBlank(meta.getName())
                    ? meta.getName() : resolveNameHint(task);

            ScriptRevision revision = new ScriptRevision();
            revision.setTaskId(taskId);
            revision.setScriptName(scriptName);
            revision.setOwnerUserId(task.getOwnerUserId());
            revision.setKind(task.getKind());
            revision.setContent(generated.content());
            revision.setMetaJson(meta == null ? null : JsonUtils.toJson(meta));
            revision.setRoundNo(round);
            revision.setStatus(ScriptRevisionStatusEnum.DRAFT.getValue());
            revisionService.create(revision);
            lastRevisionId = revision.getId();
            revisionService.supersedePrevious(taskId, revision.getId());
            appendEvent(revision.getId(), round, ScriptRevisionEventTypeEnum.GENERATE, "PASS",
                    "生成脚本", generated.model(), generated.durationMs());

            // ---------- STATIC ----------
            devTaskService.updateStage(taskId, "STATIC", round);
            StaticAnalysisResult staticResult = staticAnalyzer.analyze(generated.content());
            updateRevision(revision.getId(), r -> {
                r.setStaticStatus(staticResult.passed() ? "PASS" : "FAIL");
                r.setStaticJson(JsonUtils.toJson(staticResult));
            });
            appendEvent(revision.getId(), round, ScriptRevisionEventTypeEnum.STATIC,
                    staticResult.passed() ? "PASS" : "FAIL", "静态扫描", null, 0L);
            if (!staticResult.passed()) {
                revisionService.updateStatus(revision.getId(), ScriptRevisionStatusEnum.STATIC_FAILED);
                feedback = staticResult.violations();
                previousContent = generated.content();
                continue;
            }

            // ---------- AI_REVIEW ----------
            devTaskService.updateStage(taskId, "AI_REVIEW", round);
            ReviewVerdict verdict;
            try {
                verdict = reviewer.review(generated.content());
            } catch (RuntimeException e) {
                verdict = new ReviewVerdict(false, List.of("审核执行失败: " + e.getMessage()), null);
            }
            ReviewVerdict finalVerdict = verdict;
            updateRevision(revision.getId(), r -> {
                r.setAiReviewStatus(finalVerdict.safe() ? "SAFE" : "UNSAFE");
                r.setAiReviewJson(JsonUtils.toJson(finalVerdict));
            });
            appendEvent(revision.getId(), round, ScriptRevisionEventTypeEnum.AI_REVIEW,
                    finalVerdict.safe() ? "SAFE" : "UNSAFE", "AI 安全审核", finalVerdict.model(), 0L);
            if (!verdict.safe()) {
                revisionService.updateStatus(revision.getId(), ScriptRevisionStatusEnum.AI_REJECTED);
                feedback = verdict.reasons();
                previousContent = generated.content();
                continue;
            }

            // ---------- TEST（双关键词，反硬编码） ----------
            devTaskService.updateStage(taskId, "TEST", round);
            TestExecution executionA = testRunner.execute(scriptName, generated.content(), keywords[0]);
            TestExecution executionB = testRunner.execute(scriptName, generated.content(), keywords[1]);
            TestReport testReport = testValidator.validate(meta, executionA, executionB);
            updateRevision(revision.getId(), r -> {
                r.setTestStatus(testReport.passed() ? "PASS" : "FAIL");
                r.setTestJson(JsonUtils.toJson(testReport));
            });
            appendEvent(revision.getId(), round, ScriptRevisionEventTypeEnum.TEST,
                    testReport.passed() ? "PASS" : "FAIL", "沙箱实测", null, 0L);
            if (!testReport.passed()) {
                revisionService.updateStatus(revision.getId(), ScriptRevisionStatusEnum.TEST_FAILED);
                feedback = testReport.messages();
                previousContent = generated.content();
                continue;
            }
            TestExecution effective = executionA.success() ? executionA : executionB;

            // ---------- QUALITY ----------
            devTaskService.updateStage(taskId, "QUALITY", round);
            QualityReport qualityReport = qualityEvaluator.evaluate(meta, effective.result());
            updateRevision(revision.getId(), r -> {
                r.setQualityStatus(qualityReport.passed() ? "PASS" : "LOW");
                r.setQualityJson(JsonUtils.toJson(qualityReport));
            });
            appendEvent(revision.getId(), round, ScriptRevisionEventTypeEnum.QUALITY,
                    qualityReport.passed() ? "PASS" : "LOW", "质量校验", null, 0L);
            if (!qualityReport.passed()) {
                revisionService.updateStatus(revision.getId(), ScriptRevisionStatusEnum.QUALITY_FAILED);
                feedback = qualityReport.reasons();
                previousContent = generated.content();
                continue;
            }

            // ---------- 通过：私有待启用 / 公开待管理员审核 ----------
            boolean isPublic = ScriptVisibilityEnum.PUBLIC.getValue().equals(task.getVisibility());
            ScriptRevisionStatusEnum finalStatus = isPublic
                    ? ScriptRevisionStatusEnum.PENDING_ADMIN
                    : ScriptRevisionStatusEnum.READY_TO_APPLY;
            revisionService.updateStatus(revision.getId(), finalStatus);
            appendEvent(revision.getId(), round, ScriptRevisionEventTypeEnum.QUALITY, "PASS",
                    isPublic ? "等待管理员审核" : "等待 owner 启用", null, 0L);
            devTaskService.markSucceeded(taskId);
            log.info("script pipeline succeeded, taskId={}, revisionId={}, status={}",
                    taskId, revision.getId(), finalStatus.getValue());
            return new PipelineResult(true, revision.getId(),
                    isPublic ? "已产出脚本，等待管理员审核" : "已产出脚本，可自助启用");
        }

        // 轮次耗尽
        if (lastRevisionId != null) {
            revisionService.updateStatus(lastRevisionId, ScriptRevisionStatusEnum.FAILED);
        }
        devTaskService.markFailed(taskId, "超过最大轮次(" + maxRounds + ")仍未通过");
        return new PipelineResult(false, lastRevisionId, "超过最大轮次仍未通过");
    }

    private void updateRevision(long revisionId, Consumer<ScriptRevision> mutator) {
        ScriptRevision update = new ScriptRevision();
        update.setId(revisionId);
        mutator.accept(update);
        revisionService.update(update);
    }

    private void appendEvent(long revisionId, int round, ScriptRevisionEventTypeEnum type,
                             String status, String summary, String model, long durationMs) {
        ScriptRevisionEvent event = new ScriptRevisionEvent();
        event.setRevisionId(revisionId);
        event.setRoundNo(round);
        event.setEventType(type.getValue());
        event.setActor(ACTOR_SYSTEM);
        event.setStatus(status);
        event.setSummary(summary);
        event.setModel(model);
        event.setDurationMs(durationMs);
        revisionService.appendEvent(event);
    }

    private String[] resolveKeywords() {
        List<String> configured = properties.getDevTestKeywords();
        if (configured != null && configured.size() >= 2) {
            return new String[]{configured.get(0), configured.get(1)};
        }
        return new String[]{"test", "sample"};
    }

    /**
     * FIX 任务：按目标地址定位既有脚本名；NEW 任务返回空（由模型在 meta 中给出）
     */
    private String resolveNameHint(ScriptDevTask task) {
        if (!ScriptDevKindEnum.FIX.getValue().equals(task.getKind()) || StrUtil.isBlank(task.getTargetUrl())) {
            return "";
        }
        return sourceService.listActive().stream()
                .filter(source -> task.getTargetUrl().equals(source.getSourceUrl()))
                .map(ScriptSource::getScriptName)
                .findFirst()
                .orElse("");
    }
}
