package com.elaina.search.ai.runtime.edit;

/**
 * 内联编辑的应用结果。
 *
 * 成功时 content 为应用后的完整文本；失败时 failureReason 说明第几组编辑、
 * 因为什么没有应用，供调用方决定回退策略并写入日志。
 *
 * @param content       应用后的完整文本；失败时为原文本
 * @param appliedCount  成功应用的编辑块数量
 * @param failureReason 失败原因；成功时为 null
 * @author elaina
 */
public record EditApplyResult(String content, int appliedCount, String failureReason) {

    /**
     * 全部编辑块都已应用
     */
    public boolean success() {
        return failureReason == null;
    }

    public static EditApplyResult applied(String content, int appliedCount) {
        return new EditApplyResult(content, appliedCount, null);
    }

    public static EditApplyResult failed(String content, int appliedCount, String failureReason) {
        return new EditApplyResult(content, appliedCount, failureReason);
    }

    /**
     * 模型没有提交编辑块，而是直接给了整篇脚本：脚本已完整，不需要再回退重写。
     */
    public static EditApplyResult fullScript(String content) {
        return new EditApplyResult(content, 0, null);
    }
}
