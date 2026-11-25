package com.elaina.search.script.doctor.pipeline.engine;

import java.util.function.Consumer;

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

    public ScriptRevision createRevision(ScriptRevision revision) {
        return revisionService.create(revision);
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
     * 追加自定义事件类型：供后续新增步骤使用，不要求同步扩展事件枚举
     */
    public void appendEvent(long revisionId, int roundNo, String eventType,
                            String status, String summary, String model, long durationMs,
                            String detailJson) {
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
        revisionService.appendEvent(event);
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
