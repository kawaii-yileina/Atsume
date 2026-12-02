package com.elaina.search.config.app;

/**
 * 订阅更新流的内部固定参数。
 *
 * 轮询频率、数量上限和快照规模决定后台请求量，
 * 属于实现约束；是否启用后台轮询由 {@link SubscriptionProperties} 控制。
 *
 * @author elaina
 */
public final class SubscriptionLimits {

    /**
     * 单个订阅两次检查的最小间隔（分钟）。
     */
    public static final int POLL_INTERVAL_MINUTES = 180;

    /**
     * 本机最大订阅数。
     */
    public static final int MAX_COUNT = 20;

    /**
     * 快照保留的条目键数量（diff 基准：最新一页的键集合）。
     */
    public static final int SNAPSHOT_SIZE = 50;

    private SubscriptionLimits() {
    }
}
