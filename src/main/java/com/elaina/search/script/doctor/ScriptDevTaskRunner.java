package com.elaina.search.script.doctor;
import com.elaina.search.script.doctor.pipeline.engine.ScriptWorkflowOrchestrator;

import java.util.concurrent.Executor;

import com.elaina.search.service.script.ScriptDevTaskService;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * 脚本开发任务运行器（A4.1 §9.13）：把任务提交到专用线程池异步执行
 *
 * @author elaina
 */
@Component
@Slf4j
public class ScriptDevTaskRunner {

    private final ScriptWorkflowOrchestrator orchestrator;

    private final ScriptDevTaskService devTaskService;

    private final Executor scriptDevExecutor;

    public ScriptDevTaskRunner(ScriptWorkflowOrchestrator orchestrator,
                               ScriptDevTaskService devTaskService,
                               @Qualifier("scriptDevExecutor") Executor scriptDevExecutor) {
        this.orchestrator = orchestrator;
        this.devTaskService = devTaskService;
        this.scriptDevExecutor = scriptDevExecutor;
    }

    /**
     * 异步执行任务（不阻塞调用方）
     */
    public void submit(long taskId) {
        // 同步领取运行代次：重复提交/取消后重试会使旧代次失效
        int generation = orchestrator.beginRun(taskId);
        scriptDevExecutor.execute(() -> {
            try {
                orchestrator.run(taskId, generation);
            } catch (Throwable e) {
                // 兜底：流水线内部已尽量落失败态，这里防止任务永久停在 RUNNING/QUEUED
                log.error("script dev task unexpected failure, taskId={}", taskId, e);
                try {
                    devTaskService.markFailed(taskId, "内部错误: " + e.getMessage());
                } catch (Throwable markError) {
                    log.error("mark script dev task failed error, taskId={}", taskId, markError);
                }
            }
        });
    }
}
