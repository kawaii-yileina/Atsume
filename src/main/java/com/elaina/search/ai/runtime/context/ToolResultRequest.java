package com.elaina.search.ai.runtime.context;

/**
 * 一次工具结果的上下文策略输入。
 *
 * @param scope    隔离范围，通常为任务 id
 * @param toolName 工具名
 * @param content  工具返回的原始文本
 * @author elaina
 */
public record ToolResultRequest(String scope, String toolName, String content) {
}
