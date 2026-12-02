package com.elaina.search.ai.runtime.spill;

/**
 * 工具结果落盘的固定参数。
 *
 * 生产环境使用 {@link #DEFAULT}；测试需要验证清理逻辑时构造独立实例。
 *
 * @param maxReadChars 单次回读的最大字符数
 * @param retentionDays 落盘文件保留天数；小于等于 0 表示不清理
 * @author elaina
 */
public record SpillLimits(int maxReadChars, int retentionDays) {

    public static final SpillLimits DEFAULT = new SpillLimits(4_000, 3);
}
