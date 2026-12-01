package com.elaina.search.ai.runtime.context.compaction;

import java.util.List;

import dev.langchain4j.data.message.ChatMessage;

/**
 * 上下文压缩请求。
 *
 * @param messages                待压缩的完整消息列表（含系统消息）
 * @param maxApproxTokens         压缩后的目标 token 上限；小于等于 0 表示只按轮次裁剪
 * @param maxTurns                最多保留的完整对话轮数；小于等于 0 表示不按轮数限制
 * @param retainRecentToolResults 最近多少个工具结果保持原样，更早的才允许裁剪
 * @author elaina
 */
public record CompactionRequest(List<ChatMessage> messages, int maxApproxTokens,
                                int maxTurns, int retainRecentToolResults) {

    /**
     * 只按 token 裁剪、不限制轮数的请求。
     */
    public static CompactionRequest byTokens(List<ChatMessage> messages, int maxApproxTokens,
                                             int retainRecentToolResults) {
        return new CompactionRequest(messages, maxApproxTokens, 0, retainRecentToolResults);
    }
}
