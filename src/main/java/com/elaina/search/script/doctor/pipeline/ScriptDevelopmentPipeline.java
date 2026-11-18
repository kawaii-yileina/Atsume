package com.elaina.search.script.doctor.pipeline;
import com.elaina.search.script.doctor.generate.GeneratedScript;
import com.elaina.search.script.doctor.generate.ScriptGenerationRequest;
import com.elaina.search.script.doctor.generate.ScriptGenerator;
import com.elaina.search.script.doctor.review.ReviewVerdict;
import com.elaina.search.script.doctor.review.ScriptReviewer;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.entity.script.ScriptRevisionEvent;
import com.elaina.search.model.entity.script.ScriptSource;
import com.elaina.search.model.enums.ScriptDevKindEnum;
import com.elaina.search.model.enums.ScriptDevTaskStatusEnum;
import com.elaina.search.model.enums.ScriptRevisionEventTypeEnum;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.model.enums.ScriptVisibilityEnum;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.model.ScriptMetaParser;
import com.elaina.search.script.analyze.ScriptStaticAnalyzer;
import com.elaina.search.script.test.ScriptTestRunner;
import com.elaina.search.script.test.ScriptTestValidator;
import com.elaina.search.script.analyze.StaticAnalysisResult;
import com.elaina.search.script.test.TestExecution;
import com.elaina.search.script.test.TestReport;
import com.elaina.search.script.quality.QualityEvaluator;
import com.elaina.search.script.quality.QualityReport;
import com.elaina.search.service.script.ScriptDevTaskService;
import com.elaina.search.service.script.ScriptRevisionService;
import com.elaina.search.service.script.ScriptSourceService;
import com.elaina.search.utils.text.JsonUtils;

import cn.hutool.core.util.StrUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 脚本开发流水线编排器（A4.1 §9.5 状态机）
 *
 * GENERATE → STATIC → AI_REVIEW → TEST(双关键词) → QUALITY → READY_TO_APPLY / PENDING_ADMIN
 * 任一环节失败 → 记录反馈进入下一轮 REVISE，轮次上限 MAX_ROUNDS
 *
 * 只依赖接口（生成器/审核器/分析器/测试器/评估器/服务），便于单测与替换。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class ScriptDevelopmentPipeline {

    private static final String ACTOR_SYSTEM = "SYSTEM";

    /**
     * 沙箱实测候选关键词上限：控制单次任务的关键词尝试次数（每次都会真实执行脚本）
     */
    private static final int MAX_TEST_KEYWORD_CANDIDATES = 6;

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
     * 每个任务的运行代次：retry 会递增，旧代次的流水线在下一个检查点自行退出，
     * 避免"取消→立即重试"后新旧两条流水线并发跑同一任务
     */
    private final java.util.concurrent.ConcurrentHashMap<Long, Integer> runGenerations =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * 开始一次运行并返回本次代次（retry/重复提交会使旧代次失效）
     */
    public int beginRun(long taskId) {
        return runGenerations.merge(taskId, 1, Integer::sum);
    }

    /**
     * 同步执行整个流水线（由异步任务运行器调用）
     */
    public PipelineResult run(long taskId) {
        return run(taskId, beginRun(taskId));
    }

    /**
     * 同步执行整个流水线（指定代次；代次失效或任务被取消时尽早退出）
     */
    public PipelineResult run(long taskId, int generation) {
        ScriptDevTask task = devTaskService.getById(taskId);
        if (task == null) {
            return new PipelineResult(false, null, "任务不存在");
        }
        if (!generator.available()) {
            devTaskService.markFailed(taskId, "生成模型不可用");
            return new PipelineResult(false, null, "生成模型不可用");
        }
        int maxRounds = Math.max(properties.getDevMaxRounds(), 1);

        String previousContent = null;
        List<String> feedback = List.of();
        Long lastRevisionId = null;

        for (int round = 1; round <= maxRounds; round++) {
            // 每轮开始前检查取消/代次失效：不再启动新轮次，避免继续消耗模型/源站资源
            if (isAborted(taskId, generation)) {
                log.info("script dev task aborted before round, taskId={}, round={}, generation={}",
                        taskId, round, generation);
                return new PipelineResult(false, lastRevisionId, "任务已取消或已被重新开始");
            }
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

            // ---------- TEST（站点适配关键词，反硬编码） ----------
            devTaskService.updateStage(taskId, "TEST", round);
            TestOutcome testOutcome = executeTests(meta, scriptName, generated.content());
            TestReport testReport = testOutcome.report();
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
            TestExecution effective = testOutcome.effective();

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
            if (isAborted(taskId, generation)) {
                // 取消/代次失效发生在收尾前：不回写成功态（markSucceeded 内部也会拦截）
                log.info("script dev task aborted before finish, taskId={}, revisionId={}", taskId, revision.getId());
                return new PipelineResult(false, revision.getId(), "任务已取消或已被重新开始");
            }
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

    /**
     * 运行是否已中止：任务被取消，或该任务的运行代次已被更新的运行取代
     */
    private boolean isAborted(long taskId, int generation) {
        Integer current = runGenerations.get(taskId);
        if (current == null || current != generation) {
            return true;
        }
        ScriptDevTask latest = devTaskService.getById(taskId);
        return latest != null && ScriptDevTaskStatusEnum.CANCELED.getValue().equals(latest.getStatus());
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
     * 沙箱实测：优先用脚本 meta.testKeywords（站点适配），按候选顺序执行，选取两个"有结果且不同"的
     * 关键词交给校验器；若都无结果，则用前两个候选让校验器给出明确失败原因。
     */
    private TestOutcome executeTests(ScriptMeta meta, String scriptName, String content) {
        List<String> candidates = candidateKeywords(meta);
        List<TestExecution> nonEmpty = new ArrayList<>();
        TestExecution fallbackA = null;
        TestExecution fallbackB = null;
        for (String keyword : candidates) {
            TestExecution execution = testRunner.execute(scriptName, content, keyword);
            if (fallbackA == null) {
                fallbackA = execution;
            } else if (fallbackB == null) {
                fallbackB = execution;
            }
            if (execution.success() && !itemKeys(execution).isEmpty()) {
                if (nonEmpty.isEmpty()) {
                    nonEmpty.add(execution);
                } else if (nonEmpty.size() == 1 && !itemKeys(execution).equals(itemKeys(nonEmpty.get(0)))) {
                    nonEmpty.add(execution);
                    break;
                }
            }
        }
        TestExecution a = !nonEmpty.isEmpty() ? nonEmpty.get(0) : fallbackA;
        TestExecution b = nonEmpty.size() >= 2 ? nonEmpty.get(1) : fallbackB;
        if (a == null) {
            a = testRunner.execute(scriptName, content, candidates.get(0));
        }
        if (b == null) {
            b = testRunner.execute(scriptName, content,
                    candidates.size() > 1 ? candidates.get(1) : candidates.get(0));
        }
        TestReport report = testValidator.validate(meta, a, b);
        return new TestOutcome(report, a.success() ? a : b);
    }

    /**
     * 候选关键词：脚本声明的 testKeywords 优先，其后拼接配置兜底池；去重并限制数量以控制沙箱执行次数
     */
    private List<String> candidateKeywords(ScriptMeta meta) {
        List<String> candidates = new ArrayList<>();
        if (meta != null && meta.getTestKeywords() != null) {
            meta.getTestKeywords().stream()
                    .filter(StrUtil::isNotBlank).map(String::trim)
                    .forEach(candidates::add);
        }
        if (properties.getDevTestKeywords() != null) {
            properties.getDevTestKeywords().stream()
                    .filter(StrUtil::isNotBlank).map(String::trim)
                    .forEach(candidates::add);
        }
        List<String> distinct = candidates.stream().distinct().toList();
        if (distinct.size() < 2) {
            return List.of("test", "sample");
        }
        int limit = Math.min(distinct.size(), MAX_TEST_KEYWORD_CANDIDATES);
        return distinct.subList(0, limit);
    }

    /**
     * 提取条目 URL 集合（用于判断两个关键词结果是否不同）
     */
    private Set<String> itemKeys(TestExecution execution) {
        Object raw = execution.result() == null ? null : execution.result().get("items");
        if (!(raw instanceof List<?> list)) {
            return Set.of();
        }
        Set<String> keys = new LinkedHashSet<>();
        for (Object element : list) {
            if (element instanceof Map<?, ?> map) {
                Object url = map.get("url");
                if (url == null) {
                    url = map.get("thumbUrl");
                }
                if (url != null) {
                    keys.add(String.valueOf(url));
                }
            }
        }
        return keys;
    }

    /**
     * 一次沙箱测试的产物：校验报告 + 用于后续质量评估的有效执行
     */
    private record TestOutcome(TestReport report, TestExecution effective) {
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
