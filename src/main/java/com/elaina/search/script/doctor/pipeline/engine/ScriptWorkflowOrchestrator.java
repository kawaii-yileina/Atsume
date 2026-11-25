package com.elaina.search.script.doctor.pipeline.engine;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.model.enums.ScriptDevTaskStatusEnum;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.script.doctor.generate.ScriptGenerator;
import com.elaina.search.script.doctor.pipeline.FixTargetResolver;
import com.elaina.search.script.doctor.pipeline.PipelineContext;
import com.elaina.search.script.doctor.pipeline.PipelineResult;
import com.elaina.search.script.doctor.pipeline.RoundResult;
import com.elaina.search.service.script.ScriptDevTaskService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 脚本开发工作流编排器。
 *
 * 只负责任务级的事情：轮次循环、取消/代次检查、最大轮次、最终任务状态和收尾。
 * 轮内的节点顺序与失败去向由 {@link WorkflowExecutor} 按工作流图负责。
 *
 * GENERATE → STATIC → AI_REVIEW → TEST → PAGINATION → QUALITY
 * 任一检查失败 → 收集反馈进入下一轮；轮次上限后标记失败。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class ScriptWorkflowOrchestrator {

    private final ScriptProperties properties;

    private final ScriptGenerator generator;

    private final WorkflowExecutor workflowExecutor;

    private final PipelineRecorder recorder;

    private final ScriptDevTaskService devTaskService;

    private final FixTargetResolver fixTargetResolver;

    /**
     * 每个任务的运行代次：retry 会递增，旧代次的流水线在下一个检查点自行退出，
     * 避免“取消→立即重试”后新旧两条流水线并发跑同一任务。
     */
    private final ConcurrentHashMap<Long, Integer> runGenerations = new ConcurrentHashMap<>();

    /**
     * 开始一次运行并返回本次代次（retry/重复提交会使旧代次失效）
     */
    public int beginRun(long taskId) {
        return runGenerations.merge(taskId, 1, Integer::sum);
    }

    /**
     * 同步执行整个工作流（由异步任务运行器调用）
     */
    public PipelineResult run(long taskId) {
        return run(taskId, beginRun(taskId));
    }

    /**
     * 同步执行整个工作流（指定代次；代次失效或任务被取消时尽早退出）
     */
    public PipelineResult run(long taskId, int generation) {
        ScriptDevTask task = devTaskService.getById(taskId);
        if (task == null) {
            return new PipelineResult(false, null, "任务不存在");
        }
        if (!generator.available()) {
            recorder.markFailed(taskId, "生成模型不可用");
            return new PipelineResult(false, null, "生成模型不可用");
        }
        int maxRounds = Math.max(properties.getDevMaxRounds(), 1);

        // 修复任务以原脚本为底稿：强制沿用原脚本名，并把它作为第一轮的上一版内容。
        // 原脚本可能来自数据库，也可能是内置源；两者都要能被修复，否则会生成一个同名新脚本。
        FixTargetResolver.FixTarget fixTarget = fixTargetResolver.resolve(task);
        String previousContent = fixTarget == null ? null : fixTarget.content();
        String forcedScriptName = fixTarget == null ? "" : fixTarget.scriptName();
        List<String> feedback = List.of();
        Long lastRevisionId = null;

        for (int round = 1; round <= maxRounds; round++) {
            // 每轮开始前检查取消/代次失效：不再启动新轮次，避免继续消耗模型/源站资源
            if (isAborted(taskId, generation)) {
                log.info("script dev task aborted before round, taskId={}, round={}, generation={}",
                        taskId, round, generation);
                return new PipelineResult(false, lastRevisionId, "任务已取消或已被重新开始");
            }

            PipelineContext context = new PipelineContext(task, generation, round,
                    () -> isAborted(taskId, generation), forcedScriptName, previousContent, feedback);
            RoundResult result = workflowExecutor.execute(context);
            if (context.getRevisionId() > 0) {
                lastRevisionId = context.getRevisionId();
            }

            if (result instanceof RoundResult.Passed) {
                return finishSucceeded(taskId, generation, context, lastRevisionId);
            }
            if (result instanceof RoundResult.Failed failed) {
                feedback = failed.feedback();
                if (context.getGeneratedContent() != null) {
                    previousContent = context.getGeneratedContent();
                }
                continue;
            }
            if (result instanceof RoundResult.Aborted aborted) {
                log.info("script dev task aborted, taskId={}, reason={}", taskId, aborted.message());
                return new PipelineResult(false, lastRevisionId, aborted.message());
            }
            if (result instanceof RoundResult.TerminalFailed terminalFailed) {
                recorder.markFailed(taskId, terminalFailed.message());
                return new PipelineResult(false, lastRevisionId, terminalFailed.message());
            }
            // 理论上不可达；保留明确失败，避免任务停在 RUNNING
            recorder.markFailed(taskId, "未知的轮次结果");
            return new PipelineResult(false, lastRevisionId, "未知的轮次结果");
        }

        // 轮次耗尽
        if (lastRevisionId != null) {
            recorder.updateRevisionStatus(lastRevisionId, ScriptRevisionStatusEnum.FAILED);
        }
        recorder.markFailed(taskId, "超过最大轮次(" + maxRounds + ")仍未通过");
        return new PipelineResult(false, lastRevisionId, "超过最大轮次仍未通过");
    }

    /**
     * 收尾：取消检查通过后把修订置为可启用，并写入任务终态。
     */
    private PipelineResult finishSucceeded(long taskId, int generation, PipelineContext context,
                                           Long lastRevisionId) {
        if (isAborted(taskId, generation)) {
            // 取消/代次失效发生在收尾前：不回写成功态（markSucceeded 内部也会拦截）
            log.info("script dev task aborted before finish, taskId={}, revisionId={}",
                    taskId, lastRevisionId);
            return new PipelineResult(false, lastRevisionId, "任务已取消或已被重新开始");
        }
        // 防御异常计划：没有产出修订却走到收尾时不能假装成功
        if (context.getRevisionId() <= 0) {
            String message = "工作流结束时没有可启用的修订";
            recorder.markFailed(taskId, message);
            return new PipelineResult(false, lastRevisionId, message);
        }
        recorder.updateRevisionStatus(context.getRevisionId(), ScriptRevisionStatusEnum.READY_TO_APPLY);
        if (context.getWarningMessage() != null) {
            // 分页无法验证不阻断启用，但任务状态必须诚实地标成“有未验证项”
            String warning = context.getWarningMessage();
            recorder.markSucceededWithWarning(taskId, warning);
            log.info("script pipeline succeeded with warning, taskId={}, revisionId={}, warning={}",
                    taskId, lastRevisionId, warning);
            return new PipelineResult(true, lastRevisionId, "已产出脚本，可立即启用；分页未验证");
        }
        recorder.markSucceeded(taskId);
        log.info("script pipeline succeeded, taskId={}, revisionId={}, status={}",
                taskId, lastRevisionId, ScriptRevisionStatusEnum.READY_TO_APPLY.getValue());
        return new PipelineResult(true, lastRevisionId, "已产出脚本，可立即启用");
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
        return latest != null && ScriptDevTaskStatusEnum.CANCELED
                .getValue().equals(latest.getStatus());
    }
}
