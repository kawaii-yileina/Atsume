package com.elaina.search.job.once;

import com.elaina.search.service.content.PostEsService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 全量同步任务（一次性）：MySQL → ES
 * 不随应用启动自动执行，由管理端接口 POST /sync/full 手动触发，
 * 用于：首次初始化索引、索引结构变更后重建、数据不一致兜底修复。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class FullSyncPostToEs {

    private final PostEsService postEsService;

    /**
     * 执行全量同步，返回同步总条数
     */
    public long run() {
        log.info("FullSyncPostToEs start");
        long total = postEsService.fullSyncToEs();
        log.info("FullSyncPostToEs end, total={}", total);
        return total;
    }
}
