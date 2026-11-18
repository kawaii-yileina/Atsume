package com.elaina.search.job.cycle;

import java.time.LocalDateTime;

import com.elaina.search.config.app.SyncProperties;
import com.elaina.search.service.content.PostEsService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 定时增量同步：MySQL → ES（兜底补偿双写丢失）
 * 方案要点：查询窗口（5 分钟）大于任务间隔（1 分钟），窗口重叠保证不漏数据；
 * 依赖 update_time 索引；写入按 id upsert 幂等，可安全重复执行。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class IncSyncPostToEs {

    private final PostEsService postEsService;

    private final SyncProperties syncProperties;

    /**
     * 每分钟执行一次，开关由 nexus.sync.inc-sync-enabled 控制
     */
    @Scheduled(fixedRate = 60_000L)
    public void run() {
        if (!syncProperties.isIncSyncEnabled()) {
            return;
        }
        // 查询近 N 分钟变更（窗口 > 间隔，重叠覆盖）
        LocalDateTime minUpdateTime = LocalDateTime.now().minusMinutes(syncProperties.getIncWindowMinutes());
        try {
            long synced = postEsService.incSyncByTime(minUpdateTime);
            if (synced > 0) {
                log.info("IncSyncPostToEs finished, synced={}", synced);
            }
        } catch (Exception e) {
            // 定时任务失败不能中断调度线程：记录告警等待下一轮
            log.error("IncSyncPostToEs failed", e);
        }
    }
}
