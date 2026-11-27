package com.elaina.search.job.once;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.service.script.ScriptDevTaskService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 脚本开发任务启动回收：单机部署下，应用重启后上一进程遗留的 QUEUED/RUNNING 任务已无执行者，
 * 启动时统一标记失败，避免永久占用用户的"进行中任务"配额而无法发起新任务。
 * 由 atsume.script.reap-stale-tasks-on-startup 控制开关。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class ScriptDevTaskReaper implements ApplicationRunner {

    private static final String STALE_REASON = "服务重启导致任务中断，请重新开始";

    private final ScriptProperties scriptProperties;

    private final ScriptDevTaskService devTaskService;

    @Override
    public void run(ApplicationArguments args) {
        if (!scriptProperties.isReapStaleTasksOnStartup()) {
            return;
        }
        try {
            int reaped = devTaskService.failActiveTasks(STALE_REASON);
            if (reaped > 0) {
                log.warn("reaped {} stale script dev tasks on startup", reaped);
            }
        } catch (Exception e) {
            // 回收失败不阻断应用启动：不影响正常业务
            log.error("reap stale script dev tasks failed", e);
        }
    }
}
