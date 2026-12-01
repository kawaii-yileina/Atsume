package com.elaina.search.ai.runtime.context.compaction;

import com.elaina.search.ai.runtime.usage.ModelUsage;

/**
 * 上下文摘要器：把较早的对话整理成一份可继续使用的检查点。
 *
 * 与直接丢弃旧轮次相比，检查点保留任务目标、已确认事实和失败原因，
 * 模型不会因为上下文变短而忘记已经查过什么。实现与具体 Agent 无关，
 * 聊天 Agent 与脚本探查共用。
 *
 * @author elaina
 */
@FunctionalInterface
public interface ContextSummarizer {

    /**
     * 生成检查点。
     *
     * 无法压缩时返回空摘要而不是抛出异常，由调用方决定回退方式；
     * 只有供应商或网络异常才允许抛出，压缩器会自行降级。
     *
     * @param request 摘要请求
     * @return 摘要正文与本次调用的真实用量
     */
    Summary summarize(SummaryRequest request);

    /**
     * 摘要请求。
     *
     * @param previousSummary 上一份检查点正文；首次压缩时为空字符串，实现应在此基础上增量更新
     * @param transcript      需要压缩的较早轮次纯文本记录
     * @param targetTokens    摘要正文的目标 token 上限（近似值）
     */
    record SummaryRequest(String previousSummary, String transcript, int targetTokens) {

        public SummaryRequest {
            previousSummary = previousSummary == null ? "" : previousSummary;
            transcript = transcript == null ? "" : transcript;
            targetTokens = Math.max(targetTokens, 1);
        }

        /**
         * 是否已经有一份可增量更新的检查点。
         */
        public boolean hasPreviousSummary() {
            return !previousSummary.isBlank();
        }
    }

    /**
     * 摘要结果。
     *
     * @param text  摘要正文；为空表示没有压缩成功
     * @param usage 本次摘要调用的真实用量
     */
    record Summary(String text, ModelUsage usage) {

        public Summary {
            text = text == null ? "" : text;
            usage = usage == null ? ModelUsage.EMPTY : usage;
        }

        /**
         * 没有可用摘要。
         */
        public static Summary empty() {
            return new Summary("", ModelUsage.EMPTY);
        }

        /**
         * 摘要正文是否可用于替换旧轮次。
         */
        public boolean usable() {
            return !text.isBlank();
        }
    }
}
