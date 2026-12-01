package com.elaina.search.ai.runtime.context;

/**
 * 工具结果上下文策略。
 *
 * 所有工具结果进入模型上下文前都应该经过这里，而不是让各个工具自己决定截断长度。
 * 需要落盘、按工具类型定制或完全透传时，替换实现即可，不需要改动 Agent 循环。
 *
 * @author elaina
 */
@FunctionalInterface
public interface ToolResultPolicy {

    /**
     * 处理一次工具结果；实现必须保证不抛异常，否则会中断 Agent 循环。
     */
    ToolResult apply(ToolResultRequest request);
}
