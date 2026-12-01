package com.elaina.search.ai.runtime.loop;

import com.elaina.search.ai.runtime.usage.ModelUsage;

/**
 * Agent 循环观测点：调用方可以记录日志、落库或统计，不改变循环行为。
 *
 * @author elaina
 */
public interface AgentLoopListener {

    /**
     * 一次模型调用完成。
     *
     * @param callIndex 第几次模型调用，从 1 开始
     * @param usage     本次调用的真实用量
     */
    default void onModelCall(int callIndex, ModelUsage usage) {
    }

    /**
     * 准备执行一次工具调用。
     */
    default void onToolCall(int step, String toolName, String arguments) {
    }

    /**
     * 一次工具结果已进入上下文策略处理。
     */
    default void onToolResult(int step, String toolName, int rawChars, boolean truncated) {
    }

    /**
     * 上下文发生压缩。
     */
    default void onCompacted(int beforeTokens, int afterTokens) {
    }
}
