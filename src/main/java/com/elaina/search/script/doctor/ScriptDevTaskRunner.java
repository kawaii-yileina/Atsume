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
                // 先落失败态再记日志：日志链路本身也可能失败（例如运行中 jar 被替换导致类加载失败），
                // 顺序反了会让任务永远停在 RUNNING
                if (orchestrator.isCurrentRun(taskId, generation)) {
                    try {
                        devTaskService.markFailed(taskId, "内部错误: " + e.getMessage());
                    } catch (Throwable markError) {
                        e.addSuppressed(markError);
                    }
                }
                log.error("script dev task unexpected failure, taskId={}", taskId, e);
            }
        });
    }
}
