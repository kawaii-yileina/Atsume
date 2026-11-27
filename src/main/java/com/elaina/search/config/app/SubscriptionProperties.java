package com.elaina.search.config.app;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 订阅更新流配置（atsume.subscription.*）
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.subscription")
public class SubscriptionProperties {

    /**
     * 订阅更新流总开关
     */
    private boolean enabled = true;

    /**
     * 轮询间隔（分钟）：单个订阅两次检查的最小间隔（用户决策：3 小时）
     */
    private int pollIntervalMinutes = 180;

    /**
     * 巡检任务自身运行间隔（分钟）：每轮只处理"到期"的订阅
     */
    private int scanIntervalMinutes = 10;

    /**
     * 本机最大订阅数
     */
    private int maxCount = 20;

    /**
     * 快照保留的条目键数量（diff 基准：最新一页的键集合）
     */
    private int snapshotSize = 50;
}
