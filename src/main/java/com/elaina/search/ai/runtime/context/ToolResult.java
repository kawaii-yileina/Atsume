package com.elaina.search.ai.runtime.context;

/**
 * 工具结果进入模型上下文前的统一结果。
 *
 * @param content   实际进入上下文的内容（可能已截断，并附带落盘路径）
 * @param truncated 是否发生截断
 * @param spillPath 完整内容落盘路径；未落盘时为 null
 * @author elaina
 */
public record ToolResult(String content, boolean truncated, String spillPath) {

    /**
     * 未做任何处理的结果。
     */
    public static ToolResult untouched(String content) {
        return new ToolResult(content == null ? "" : content, false, null);
    }
}
