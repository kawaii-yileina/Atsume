package com.elaina.search.ai.memory;

import java.util.List;

import com.elaina.search.ai.runtime.context.CharRatioTokenEstimator;
import com.elaina.search.ai.runtime.context.compaction.CompactedContext;
import com.elaina.search.ai.runtime.context.compaction.CompactionRequest;
import com.elaina.search.ai.runtime.context.compaction.ContextCompactor;
import com.elaina.search.ai.runtime.context.compaction.TurnWindowContextCompactor;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;

/**
 * 按"轮次"压缩的会话记忆。
 *
 * 压缩规则由 {@link ContextCompactor} 统一实现，聊天 Agent 与脚本生成 Agent 共用同一套
 * 上下文压缩能力。本类只负责读写存储，不再自己维护一份裁剪算法。
 *
 * 压缩结果会回写存储：摘要只生成一次，后续读取直接复用它，不会每次都重复调用模型。
 *
 * 存储是整存整取的，读写必须串行：同一会话并发追加时，后写的整份快照会覆盖先写的内容。
 *
 * @author elaina
 */
public class RoundWindowChatMemory implements ChatMemory {

    private final Object id;

    private final ChatMemoryStore store;

    private final int maxTurns;

    private final int maxApproxTokens;

    private final ContextCompactor compactor;

    public RoundWindowChatMemory(Object id, ChatMemoryStore store, int maxTurns, int maxApproxTokens) {
        this(id, store, maxTurns, maxApproxTokens,
                new TurnWindowContextCompactor(new CharRatioTokenEstimator()));
    }

    public RoundWindowChatMemory(Object id, ChatMemoryStore store, int maxTurns,
                                 int maxApproxTokens, ContextCompactor compactor) {
        this.id = id;
        this.store = store;
        // 0 表示不限制，不能提升到 1，否则「不限制」会变成「只保留一轮」
        this.maxTurns = Math.max(maxTurns, 0);
        this.maxApproxTokens = Math.max(maxApproxTokens, 0);
        this.compactor = compactor == null
                ? new TurnWindowContextCompactor(new CharRatioTokenEstimator()) : compactor;
    }

    @Override
    public Object id() {
        return id;
    }

    @Override
    public synchronized void add(ChatMessage message) {
        List<ChatMessage> messages = new java.util.ArrayList<>(store.getMessages(id));
        messages.add(message);
        store.updateMessages(id, trim(messages));
    }

    @Override
    public synchronized List<ChatMessage> messages() {
        return trim(store.getMessages(id));
    }

    @Override
    public synchronized void clear() {
        store.deleteMessages(id);
    }

    /**
     * 保留系统消息前缀 + 最近若干整轮；超限时由压缩器把更早的轮次压成摘要。
     */
    private List<ChatMessage> trim(List<ChatMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return List.of();
        }
        CompactedContext compacted = compactor.compact(
                new CompactionRequest(messages, maxApproxTokens, maxTurns, 2));
        if (compacted.changed()) {
            store.updateMessages(id, compacted.messages());
        }
        return compacted.messages();
    }
}
