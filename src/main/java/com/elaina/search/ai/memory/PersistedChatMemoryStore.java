package com.elaina.search.ai.memory;

import java.util.List;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;

/**
 * 会话记忆存储接口扩展：暴露记忆清空能力（画像隐私红线：可查看可清除）
 *
 * @author elaina
 */
public interface PersistedChatMemoryStore extends ChatMemoryStore {

    /**
     * 读取某会话的消息展示列表（UI 渲染用，非 Agent 记忆本体）
     */
    List<ChatMessage> getDisplayMessages(Object memoryId);

    /**
     * 追加一条展示消息（用户/AI 回复入审计与 UI）
     */
    void appendDisplayMessage(Object memoryId, ChatMessage message);

    /**
     * 追加 AI 展示消息（含结果块 JSON，刷新后仍可渲染卡片）
     */
    void appendAiDisplayMessage(Object memoryId, String text, String blocksJson);
}
