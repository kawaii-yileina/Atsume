package com.elaina.search.config.app;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 数据同步配置（nexus.sync.*，全部可外部化调整）
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "nexus.sync")
public class SyncProperties {

    /**
     * 双写开关：业务事务提交后同步写 ES
     */
    private boolean dualWrite = true;

    /**
     * 定时增量同步开关
     */
    private boolean incSyncEnabled = true;

    /**
     * 增量查询时间窗口（分钟）：窗口应大于任务间隔，保证重叠覆盖不漏数据
     */
    private int incWindowMinutes = 5;

    /**
     * 增量同步分批大小（bulk 每批条数）
     */
    private int incBatchSize = 500;

    /**
     * 启动引导开关：ES 索引为空时自动全量同步 MySQL，保证新环境/索引重建后历史帖子可检索；
     * 索引非空则跳过，强制重建走 POST /sync/full
     */
    private boolean fullSyncOnStartup = true;
}
