package com.elaina.search.ai.memory;

import java.util.ArrayList;
import java.util.List;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;

/**
 * 按"轮次"裁剪的会话记忆（P0-3）。
 * 以 UserMessage 为一轮起点分组，工具调用/结果天然落在同一轮内，裁剪时整轮丢弃，绝不拆散配对；
 * 保留最近 maxTurns 轮；
 * 再按近似 token 预算（字符数/2）继续丢弃最旧的整轮，直到不超预算或只剩最后一轮；
 * 开头的 SystemMessage 始终保留。
 *
 *
 * @author elaina
 */
public class RoundWindowChatMemory implements ChatMemory {

    /**
     * 粗略 token 估算：中文按约 2 字符/token
     */
    private static final int CHARS_PER_TOKEN = 2;

    private final Object id;

    private final ChatMemoryStore store;

    private final int maxTurns;

    private final int maxApproxTokens;

    public RoundWindowChatMemory(Object id, ChatMemoryStore store, int maxTurns, int maxApproxTokens) {
        this.id = id;
        this.store = store;
        this.maxTurns = Math.max(maxTurns, 1);
        this.maxApproxTokens = Math.max(maxApproxTokens, 1);
    }

    @Override
    public Object id() {
        return id;
    }

    @Override
    public void add(ChatMessage message) {
        List<ChatMessage> messages = new ArrayList<>(store.getMessages(id));
        messages.add(message);
        store.updateMessages(id, trim(messages));
    }

    @Override
    public List<ChatMessage> messages() {
        return trim(store.getMessages(id));
    }

    @Override
    public void clear() {
        store.deleteMessages(id);
    }

    /**
     * 裁剪：保留 SystemMessage 前缀 + 最近若干整轮，且总近似 token 不超预算
     */
    private List<ChatMessage> trim(List<ChatMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return List.of();
        }
        List<ChatMessage> systemMessages = new ArrayList<>();
        int start = 0;
        while (start < messages.size() && messages.get(start) instanceof SystemMessage) {
            systemMessages.add(messages.get(start));
            start++;
        }
        if (start >= messages.size()) {
            return List.copyOf(systemMessages);
        }

        List<List<ChatMessage>> turns = groupIntoTurns(messages.subList(start, messages.size()));
        int keepFrom = Math.max(0, turns.size() - maxTurns);
        // 近似 token 预算：从最旧的可丢轮次开始丢
        while (keepFrom < turns.size() - 1 && approxTokens(systemMessages, turns, keepFrom) > maxApproxTokens) {
            keepFrom++;
        }

        List<ChatMessage> kept = new ArrayList<>(systemMessages);
        for (int i = keepFrom; i < turns.size(); i++) {
            kept.addAll(turns.get(i));
        }
        return kept;
    }

    private List<List<ChatMessage>> groupIntoTurns(List<ChatMessage> messages) {
        List<List<ChatMessage>> turns = new ArrayList<>();
        List<ChatMessage> current = null;
        for (ChatMessage message : messages) {
            if (message instanceof UserMessage || current == null) {
                current = new ArrayList<>();
                turns.add(current);
            }
            current.add(message);
        }
        return turns;
    }

    private int approxTokens(List<ChatMessage> systemMessages, List<List<ChatMessage>> turns, int fromTurn) {
        int chars = 0;
        for (ChatMessage message : systemMessages) {
            chars += approxChars(message);
        }
        for (int i = fromTurn; i < turns.size(); i++) {
            for (ChatMessage message : turns.get(i)) {
                chars += approxChars(message);
            }
        }
        return chars / CHARS_PER_TOKEN;
    }

    private int approxChars(ChatMessage message) {
        if (message instanceof SystemMessage systemMessage) {
            return length(systemMessage.text());
        }
        if (message instanceof UserMessage userMessage) {
            return length(userMessage.singleText());
        }
        if (message instanceof AiMessage aiMessage) {
            int chars = length(aiMessage.text());
            if (aiMessage.hasToolExecutionRequests()) {
                for (var request : aiMessage.toolExecutionRequests()) {
                    chars += length(request.name()) + length(request.arguments());
                }
            }
            return chars;
        }
        if (message instanceof ToolExecutionResultMessage resultMessage) {
            return length(resultMessage.text());
        }
        return 0;
    }

    private int length(String value) {
        return value == null ? 0 : value.length();
    }
}
