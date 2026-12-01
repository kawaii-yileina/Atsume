package com.elaina.search.script.doctor.pipeline.engine;

import java.util.function.Consumer;

import com.elaina.search.ai.runtime.usage.ModelUsage;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.entity.script.ScriptRevisionEvent;
import com.elaina.search.model.enums.ScriptRevisionEventTypeEnum;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.service.script.ScriptDevTaskService;
import com.elaina.search.service.script.ScriptRevisionService;
import com.elaina.search.service.script.ScriptRevisionStepService;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 工作流持久化门面：统一写任务阶段、时间线事件、修订字段和通用步骤结果。
 *
 * 所有方法都走各 Service 的短事务，绝不在模型调用或站点测试外面包长事务。
 *
 * @author elaina
 */
@Component
@RequiredArgsConstructor
public class PipelineRecorder {

    private static final String ACTOR_SYSTEM = "SYSTEM";

    private final ScriptDevTaskService devTaskService;

    private final ScriptRevisionService revisionService;

    private final ScriptRevisionStepService revisionStepService;

    public void markRunning(long taskId, String stage, int roundNo) {
        devTaskService.markRunning(taskId, stage, roundNo);
    }

    public void updateStage(long taskId, String stage, int roundNo) {
        devTaskService.updateStage(taskId, stage, roundNo);
    }

    public void markSucceeded(long taskId) {
        devTaskService.markSucceeded(taskId);
    }

    public void markSucceededWithWarning(long taskId, String warningMessage) {
        devTaskService.markSucceededWithWarning(taskId, warningMessage);
    }

    public void markFailed(long taskId, String errorMessage) {
        devTaskService.markFailed(taskId, errorMessage);
    }

    /**
     * 结束任务并写入续跑点
     */
    public void markFailedWithResume(long taskId, String errorMessage, String resumeNode,
                                     Long resumeRevisionId) {
        devTaskService.markFailedWithResume(taskId, errorMessage, resumeNode, resumeRevisionId);
    }

    public void clearResumePoint(long taskId) {
        devTaskService.clearResumePoint(taskId);
    }

    public ScriptRevision createRevision(ScriptRevision revision) {
        return revisionService.create(revision);
    }

    public ScriptRevision getRevision(long revisionId) {
        return revisionService.getById(revisionId);
    }

    public void supersedePrevious(long taskId, long revisionId) {
        revisionService.supersedePrevious(taskId, revisionId);
    }

    public void updateRevisionStatus(long revisionId, ScriptRevisionStatusEnum status) {
        revisionService.updateStatus(revisionId, status);
    }

    /**
     * 局部更新修订字段：只更新传入的列，不覆盖其他步骤刚写入的结果
     */
    public void patchRevision(long revisionId, Consumer<ScriptRevision> mutator) {
        ScriptRevision update = new ScriptRevision();
        update.setId(revisionId);
        mutator.accept(update);
        revisionService.update(update);
    }

    /**
     * 写入一条“进行中”事件，返回事件 ID；完成后用 {@link #finishEvent} 原地推进到终态。
     * 事件类型用字符串传入，方便新增步骤不依赖事件枚举。
     * 这样用户轮询时能看到动作正在执行，而不是只看到上一个步骤的结果。
     */
    public long beginEvent(long revisionId, int roundNo, String eventType, String summary) {
        ScriptRevisionEvent event = new ScriptRevisionEvent();
        event.setRevisionId(revisionId);
        event.setRoundNo(roundNo);
        event.setEventType(eventType);
        event.setActor(ACTOR_SYSTEM);
        event.setStatus("RUNNING");
        event.setSummary(summary);
        revisionService.appendEvent(event);
        return event.getId() == null ? 0L : event.getId();
    }

    /**
     * 把“进行中”事件推进到终态；事件 ID 缺失时补一条终态事件，保证时间线不会停在 RUNNING。
     */
    public void finishEvent(long eventId, long revisionId, int roundNo, String eventType,
                            String status, String summary, String detailJson, long durationMs) {
        if (eventId <= 0) {
            appendEvent(revisionId, roundNo, eventType, status, summary, null, durationMs, detailJson);
            return;
        }
        ScriptRevisionEvent event = new ScriptRevisionEvent();
        event.setId(eventId);
        event.setStatus(status);
        event.setSummary(summary);
        event.setDetailJson(detailJson);
        event.setDurationMs(durationMs);
        revisionService.updateEvent(event);
    }

    public void appendEvent(long revisionId, int roundNo, ScriptRevisionEventTypeEnum type,
                            String status, String summary, String model, long durationMs) {
        appendEvent(revisionId, roundNo, type, status, summary, model, durationMs, null);
    }

    public void appendEvent(long revisionId, int roundNo, ScriptRevisionEventTypeEnum type,
                            String status, String summary, String model, long durationMs,
                            String detailJson) {
        ScriptRevisionEvent event = new ScriptRevisionEvent();
        event.setRevisionId(revisionId);
        event.setRoundNo(roundNo);
        event.setEventType(type.getValue());
        event.setActor(ACTOR_SYSTEM);
        event.setStatus(status);
        event.setSummary(summary);
        event.setDetailJson(detailJson);
        event.setModel(model);
        event.setDurationMs(durationMs);
        revisionService.appendEvent(event);
    }

    /**
     * 追加事件：类型由调用方给出，步骤事件使用 {@code ScriptPipelineNodeId} 的标识。
     * 新增事件类型前先扩展 {@link com.elaina.search.model.enums.ScriptRevisionEventTypeEnum}，不要在业务代码里散落字符串。
     */
    public void appendEvent(long revisionId, int roundNo, String eventType,
                            String status, String summary, String model, long durationMs,
                            String detailJson) {
        appendEvent(revisionId, roundNo, eventType, status, summary, model, durationMs, detailJson, null);
    }

    /**
     * 追加带真实用量的事件：模型调用类步骤必须走这里，时间线才能显示每次调用的成本。
     */
    public void appendEvent(long revisionId, int roundNo, ScriptRevisionEventTypeEnum type,
                            String status, String summary, String model, long durationMs,
                            String detailJson, ModelUsage usage) {
        appendEvent(revisionId, roundNo, type.getValue(), status, summary, model, durationMs,
                detailJson, usage);
    }

    public void appendEvent(long revisionId, int roundNo, String eventType,
                            String status, String summary, String model, long durationMs,
                            String detailJson, ModelUsage usage) {
        ScriptRevisionEvent event = new ScriptRevisionEvent();
        event.setRevisionId(revisionId);
        event.setRoundNo(roundNo);
        event.setEventType(eventType);
        event.setActor(ACTOR_SYSTEM);
        event.setStatus(status);
        event.setSummary(summary);
        event.setDetailJson(detailJson);
        event.setModel(model);
        event.setDurationMs(durationMs);
        applyUsage(event, usage);
        revisionService.appendEvent(event);
    }

    /**
     * 用量字段为空时保持 null，避免把“供应商未上报”记录成真实的 0。
     */
    private void applyUsage(ScriptRevisionEvent event, ModelUsage usage) {
        if (usage == null || usage.isEmpty()) {
            return;
        }
        event.setTokens(usage.totalTokens());
        event.setTokensInput(usage.inputTokens());
        event.setTokensOutput(usage.outputTokens());
        event.setTokensCacheRead(usage.cacheReadTokens());
        event.setTokensCacheWrite(usage.cacheWriteTokens());
    }

    public void beginStep(long revisionId, int roundNo, String stepId, String stepName) {
        revisionStepService.begin(revisionId, roundNo, stepId, stepName);
    }

    public void finishStep(long revisionId, int roundNo, String stepId, String stepName,
                           String status, String summary, String detailJson, long durationMs) {
        revisionStepService.finish(revisionId, roundNo, stepId, stepName,
                status, summary, detailJson, durationMs);
    }
}
