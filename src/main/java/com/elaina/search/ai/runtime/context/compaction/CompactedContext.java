package com.elaina.search.ai.runtime.context.compaction;

import java.util.List;

import com.elaina.search.ai.runtime.usage.ModelUsage;

import dev.langchain4j.data.message.ChatMessage;

/**
 * 压缩结果。
 *
 * 摘要式压缩会额外产生一次模型调用，因此这里同时返回这次压缩的真实用量，
 * 由 Agent 循环计入任务预算，避免压缩成本脱离计量。
 *
 * @param messages     压缩后的消息列表
 * @param changed      是否发生变化
 * @param beforeTokens 压缩前估算 token
 * @param afterTokens  压缩后估算 token
 * @param usage        压缩过程产生的模型用量；没有模型调用时为空
 * @author elaina
 */
public record CompactedContext(List<ChatMessage> messages, boolean changed,
                               int beforeTokens, int afterTokens, ModelUsage usage) {

    public CompactedContext {
        messages = messages == null ? List.of() : List.copyOf(messages);
        usage = usage == null ? ModelUsage.EMPTY : usage;
    }

    /**
     * 不产生模型调用的压缩结果。
     */
    public CompactedContext(List<ChatMessage> messages, boolean changed,
                            int beforeTokens, int afterTokens) {
        this(messages, changed, beforeTokens, afterTokens, ModelUsage.EMPTY);
    }

    /**
     * 未发生变化的原样结果。
     */
    public static CompactedContext unchanged(List<ChatMessage> messages, int tokens) {
        return new CompactedContext(messages, false, tokens, tokens, ModelUsage.EMPTY);
    }
}
