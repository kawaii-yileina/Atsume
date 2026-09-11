package com.elaina.search.script.doctor;

import java.util.concurrent.Executor;

import com.elaina.search.service.ScriptDevTaskService;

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

    private final ScriptDevelopmentPipeline pipeline;

    private final ScriptDevTaskService devTaskService;

    private final Executor scriptDevExecutor;

    public ScriptDevTaskRunner(ScriptDevelopmentPipeline pipeline,
                               ScriptDevTaskService devTaskService,
                               @Qualifier("scriptDevExecutor") Executor scriptDevExecutor) {
        this.pipeline = pipeline;
        this.devTaskService = devTaskService;
        this.scriptDevExecutor = scriptDevExecutor;
    }

    /**
     * 异步执行任务（不阻塞调用方）
     */
    public void submit(long taskId) {
        scriptDevExecutor.execute(() -> {
            try {
                pipeline.run(taskId);
            } catch (RuntimeException e) {
                // 兜底：流水线内部已尽量落失败态，这里防止任务永久停在 RUNNING
                log.error("script dev task unexpected failure, taskId={}", taskId, e);
                devTaskService.markFailed(taskId, "内部错误: " + e.getMessage());
            }
        });
    }
}
