package com.elaina.search.ai.runtime.context;

/**
 * 工具结果上下文策略的固定参数。
 *
 * 生产环境使用 {@link #DEFAULT}；测试需要更短的截断长度时构造独立实例。
 *
 * @param maxChars 单条工具结果进入上下文的最大字符数
 * @param headChars 截断后保留的头部字符数
 * @param tailChars 截断后保留的尾部字符数
 * @author elaina
 */
public record ToolResultLimits(int maxChars, int headChars, int tailChars) {

    public static final ToolResultLimits DEFAULT = new ToolResultLimits(10_000, 4_000, 1_000);
}
