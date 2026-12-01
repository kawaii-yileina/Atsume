package com.elaina.search.script.doctor.pipeline.engine;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.elaina.search.ai.runtime.usage.TaskTokenBudgetRegistry;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.enums.ScriptDevTaskStatusEnum;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.script.doctor.generate.ScriptGenerator;
import com.elaina.search.script.doctor.FixTargetResolver;
import com.elaina.search.script.doctor.pipeline.FailureCause;
import com.elaina.search.script.doctor.pipeline.PipelineContext;
import com.elaina.search.script.doctor.pipeline.PipelineResult;
import com.elaina.search.script.doctor.pipeline.RoundResult;
import com.elaina.search.script.doctor.pipeline.graph.ScriptPipelineNodeId;
import com.elaina.search.script.doctor.profile.SiteProfile;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.model.ScriptMetaParser;
import com.elaina.search.service.script.ScriptDevTaskService;

import org.apache.commons.lang3.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 脚本开发工作流编排器。
 *
 * 只负责任务级的事情：轮次循环、取消/代次检查、最大轮次、续跑、最终任务状态和收尾。
 * 轮内的节点顺序与失败去向由 {@link WorkflowExecutor} 按工作流图负责。
 *
 * 环境或模型类失败时保留当前脚本，并把它从哪个节点继续写进任务；
 * 下次重试直接复用该修订，不重新生成。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class ScriptWorkflowOrchestrator {

    /**
     * 允许续跑的节点。生成和内容质量失败都意味着脚本需要重写，没有可复用结果。
     */
    private static final Set<ScriptPipelineNodeId> RESUMABLE_NODES = Set.of(
            ScriptPipelineNodeId.STATIC,
            ScriptPipelineNodeId.AI_REVIEW,
            ScriptPipelineNodeId.TEST,
            ScriptPipelineNodeId.PAGINATION);

    private final ScriptProperties properties;

    private final ScriptGenerator generator;

    private final WorkflowExecutor workflowExecutor;

    private final PipelineRecorder recorder;

    private final ScriptDevTaskService devTaskService;

    private final FixTargetResolver fixTargetResolver;

    private final TaskTokenBudgetRegistry tokenBudgetRegistry;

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
     * 同步执行整个工作流（指定代次；代次失效或任务被取消时尽早退出）。
     *
     * 任务开始前登记 token 预算，结束时清理；生成步骤跨轮次共用同一份预算，
     * 防止某个任务在反复重写中无限消耗。预算与代次绑定，旧代结束不会清掉新代的预算。
     */
    public PipelineResult run(long taskId, int generation) {
        tokenBudgetRegistry.begin(taskId, properties.getDevTokenLimitPerTask(), generation);
        try {
            return executeRun(taskId, generation);
        } finally {
            tokenBudgetRegistry.end(taskId, generation);
        }
    }

    /**
     * 指定代次是否仍是该任务的当前运行；用于异常兜底写状态前确认没有更新的运行接管。
     */
    public boolean isCurrentRun(long taskId, int generation) {
        Integer current = runGenerations.get(taskId);
        return current != null && current == generation;
    }

    private PipelineResult executeRun(long taskId, int generation) {
        ScriptDevTask task = devTaskService.getById(taskId);
        if (task == null) {
            return new PipelineResult(false, null, "任务不存在");
        }

        ResumePoint resume = resolveResumePoint(task);
        if (resume == null && !generator.available()) {
            recorder.markFailed(taskId, "生成模型不可用");
            return new PipelineResult(false, null, "生成模型不可用");
        }

        List<String> feedback = List.of();
        String previousContent = null;
        String forcedScriptName = "";
        Long lastRevisionId = null;
        boolean resumeFallback = false;
        // 站点画像在一次运行内只探查一次，后续修复轮次复用
        SiteProfile siteProfile = null;

        // 有续跑点时先复用已有修订，从失败节点继续；只有续跑发现是脚本问题时才回退到生成轮次。
        if (resume != null) {
            if (isAborted(taskId, generation)) {
                log.info("script dev task aborted before resume, taskId={}, node={}",
                        taskId, resume.nodeId);
                return new PipelineResult(false, resume.revisionId, "任务已取消或已被重新开始");
            }
            PipelineContext resumeContext = new PipelineContext(task, generation,
                    Math.max(roundNoOf(task), 1), () -> isAborted(taskId, generation),
                    StringUtils.defaultString(resume.scriptName), resume.content, List.of(),
                    resume.startNodeId);            seedRevision(resumeContext, resume);
            RoundResult resumeResult = workflowExecutor.execute(resumeContext);
            if (resumeContext.getRevisionId() > 0) {
                lastRevisionId = resumeContext.getRevisionId();
            }
            if (resumeResult instanceof RoundResult.Passed) {
                return finishSucceeded(taskId, generation, resumeContext, lastRevisionId);
            }
            if (resumeResult instanceof RoundResult.Aborted aborted) {
                log.info("script dev task aborted during resume, taskId={}, reason={}",
                        taskId, aborted.message());
                return new PipelineResult(false, lastRevisionId, aborted.message());
            }
            if (resumeResult instanceof RoundResult.TerminalFailed terminalFailed) {
                return finishTerminalFailure(taskId, generation, resumeContext,
                        terminalFailed.message(), lastRevisionId);
            }
            // 续跑发现是脚本问题：清掉续跑点，用当前脚本作底稿进入下一轮生成
            RoundResult.Failed failed = (RoundResult.Failed) resumeResult;
            recorder.clearResumePoint(taskId);
            feedback = failed.feedback();
            previousContent = StringUtils.isNotBlank(resume.content)
                    ? resume.content : resumeContext.getGeneratedContent();
            forcedScriptName = StringUtils.defaultString(resume.scriptName);
            resumeFallback = true;
        } else {
            // 修复任务以原脚本为底稿：强制沿用原脚本名，并把它作为第一轮的上一版内容。
            FixTargetResolver.FixTarget fixTarget = fixTargetResolver.resolve(task);
            previousContent = fixTarget == null ? null : fixTarget.content();
            forcedScriptName = fixTarget == null ? "" : fixTarget.scriptName();
        }

        int maxRounds = Math.max(properties.getDevMaxRounds(), 1);
        // 续跑发现脚本问题后，生成轮次接着原轮次编号，避免时间线回退到第 1 轮
        int firstRound = resumeFallback ? Math.max(roundNoOf(task), 1) + 1 : 1;
        int generationAttempts = 0;
        // round 只用于展示和续跑编号，generationAttempts 才限制真正的生成次数：
        // 续跑失败后 round 从原轮次继续，但仍允许完整的重写预算。
        for (int round = firstRound; generationAttempts < maxRounds; round++, generationAttempts++) {
            // 每轮开始前检查取消/代次失效：不再启动新轮次，避免继续消耗模型/源站资源
            if (isAborted(taskId, generation)) {
                log.info("script dev task aborted before round, taskId={}, round={}, generation={}",
                        taskId, round, generation);
                return new PipelineResult(false, lastRevisionId, "任务已取消或已被重新开始");
            }

            PipelineContext context = new PipelineContext(task, generation, round,
                    () -> isAborted(taskId, generation), forcedScriptName, previousContent, feedback,
                    null, siteProfile);
            RoundResult result = workflowExecutor.execute(context);
            if (context.getRevisionId() > 0) {
                lastRevisionId = context.getRevisionId();
            }
            if (context.getSiteProfile() != null) {
                siteProfile = context.getSiteProfile();
            }

            if (result instanceof RoundResult.Passed) {
                return finishSucceeded(taskId, generation, context, lastRevisionId);
            }
            if (result instanceof RoundResult.Failed failed) {
                // 失败轮次把本轮脚本和反馈带到下一轮，模型在上一版基础上修，而不是从零重写。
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
                return finishTerminalFailure(taskId, generation, context,
                        terminalFailed.message(), lastRevisionId);
            }
            // 理论上不可达；保留明确失败，避免任务停在 RUNNING
            recorder.markFailed(taskId, "未知的轮次结果");
            return new PipelineResult(false, lastRevisionId, "未知的轮次结果");
        }

        // 达到生成上限仍失败：把最后一个修订标为 FAILED，任务终态不能停在 RUNNING。
        // 写终态前复检代次：末轮执行期间被取消或重试时，旧代不能覆盖新代的状态和续跑点。
        if (isAborted(taskId, generation)) {
            log.info("script dev task aborted before final failure, taskId={}, generation={}",
                    taskId, generation);
            return new PipelineResult(false, lastRevisionId, "任务已取消或已被重新开始");
        }
        if (lastRevisionId != null) {
            recorder.updateRevisionStatus(lastRevisionId, ScriptRevisionStatusEnum.FAILED);
        }
        recorder.markFailed(taskId, "超过最大轮次(" + maxRounds + ")仍未通过");
        return new PipelineResult(false, lastRevisionId, "超过最大轮次仍未通过");
    }

    /**
     * 读取并校验续跑点；指向缺失修订或不允许续跑的节点时清空，按完整流程重跑
     */
    private ResumePoint resolveResumePoint(ScriptDevTask task) {
        if (StringUtils.isBlank(task.getResumeNode()) || task.getResumeRevisionId() == null) {
            return null;
        }
        ScriptPipelineNodeId nodeId = ScriptPipelineNodeId.fromName(task.getResumeNode());
        if (nodeId == null || !RESUMABLE_NODES.contains(nodeId)) {
            recorder.clearResumePoint(task.getId());
            return null;
        }
        ScriptRevision revision = recorder.getRevision(task.getResumeRevisionId());
        if (revision == null || StringUtils.isBlank(revision.getContent())) {
            recorder.clearResumePoint(task.getId());
            return null;
        }
        // 分页验收之后的质量评估依赖本轮沙箱实测结果；从分页续跑时先补跑沙箱实测
        String startNodeId = nodeId == ScriptPipelineNodeId.PAGINATION
                ? ScriptPipelineNodeId.TEST.getName() : nodeId.getName();
        return new ResumePoint(nodeId.getName(), startNodeId, revision.getId(),
                revision.getScriptName(), revision.getContent());
    }

    /**
     * 把续跑修订的内容、名称和元数据装进上下文，后续步骤直接复用
     */
    private void seedRevision(PipelineContext context, ResumePoint resume) {
        ScriptMeta meta = ScriptMetaParser.parse(resume.content);
        context.setRevisionId(resume.revisionId);
        context.setScriptName(resume.scriptName);
        context.setGeneratedContent(resume.content);
        context.setMeta(meta);
    }

    /**
     * 终止类失败：按归因决定是否写入续跑点，并生成用户可读原因
     */
    private PipelineResult finishTerminalFailure(long taskId, int generation,
                                                 PipelineContext context,
                                                 String message, Long lastRevisionId) {
        // 末轮执行期间被取消或重试时，旧代不能写终态或清理新代的续跑点
        if (isAborted(taskId, generation)) {
            log.info("script dev task aborted before terminal failure, taskId={}, generation={}",
                    taskId, generation);
            return new PipelineResult(false, lastRevisionId, "任务已取消或已被重新开始");
        }
        FailureCause cause = context == null ? null : context.getFailureCause();
        String nodeId = context == null ? null : context.getFailedStepId();
        ScriptPipelineNodeId node = ScriptPipelineNodeId.fromName(nodeId);
        if (cause != null && cause.resumable() && node != null
                && RESUMABLE_NODES.contains(node) && lastRevisionId != null) {
            // 只记录失败原因；续跑节点和“不会重新生成”由任务接口按结构化字段统一展示
            String resumeMessage = cause.displayName() + "：" + message;
            recorder.markFailedWithResume(taskId, resumeMessage, node.getName(), lastRevisionId);
            log.info("script dev task failed with resume point, taskId={}, node={}, revisionId={}, cause={}",
                    taskId, node.getName(), lastRevisionId, cause);
            return new PipelineResult(false, lastRevisionId, resumeMessage);
        }
        recorder.markFailed(taskId, message);
        return new PipelineResult(false, lastRevisionId, message);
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
        // 脚本通过校验后先标为“可启用”，是否真正启用由用户决定。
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

    private int roundNoOf(ScriptDevTask task) {
        return task.getRoundNo() == null ? 0 : task.getRoundNo();
    }

    /**
     * 解析后的续跑点
     *
     * @param nodeId      用户看到的失败节点
     * @param startNodeId 实际执行起点
     * @param revisionId  复用的修订 id
     * @param scriptName  脚本名
     * @param content     脚本全文
     */
    private record ResumePoint(String nodeId, String startNodeId, long revisionId,
                               String scriptName, String content) {
    }
}
