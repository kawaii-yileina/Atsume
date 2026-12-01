package com.elaina.search.ai.runtime.context.compaction;

import java.util.ArrayList;
import java.util.List;

import com.elaina.search.ai.runtime.context.CharRatioTokenEstimator;
import com.elaina.search.ai.runtime.context.ChatMessageTokens;
import com.elaina.search.ai.runtime.context.TokenEstimator;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;

/**
 * 硬裁剪式上下文压缩，作为摘要压缩不可用或摘要后仍超预算时的兜底。
 *
 * 裁剪顺序：先裁剪较早的工具结果正文，再丢弃最旧的完整轮次，
 * 最后才对剩余工具结果做更激进的裁剪。系统消息始终保留，最近一轮始终保留，
 * 工具调用与对应的结果消息不会被拆散。轮次分组逻辑也由摘要式压缩复用。
 *
 * @author elaina
 */
public final class TurnWindowContextCompactor implements ContextCompactor {

    private static final String TOOL_RESULT_MARKER = "\n[... 较早的工具结果已压缩，完整内容不再保留 ...]";

    private final TokenEstimator estimator;

    public TurnWindowContextCompactor(TokenEstimator estimator) {
        this.estimator = estimator == null ? new CharRatioTokenEstimator() : estimator;
    }

    @Override
    public CompactedContext compact(CompactionRequest request) {
        List<ChatMessage> messages = request == null ? null : request.messages();
        if (messages == null || messages.isEmpty()) {
            return new CompactedContext(List.of(), false, 0, 0);
        }
        int beforeTokens = ChatMessageTokens.estimate(messages, estimator);

        List<ChatMessage> systemMessages = new ArrayList<>();
        int firstTurnIndex = 0;
        while (firstTurnIndex < messages.size() && messages.get(firstTurnIndex) instanceof SystemMessage) {
            systemMessages.add(messages.get(firstTurnIndex));
            firstTurnIndex++;
        }
        if (firstTurnIndex >= messages.size()) {
            return CompactedContext.unchanged(List.copyOf(messages), beforeTokens);
        }

        List<List<ChatMessage>> turns = groupIntoTurns(messages.subList(firstTurnIndex, messages.size()));
        int keepFrom = request.maxTurns() > 0
                ? Math.max(0, turns.size() - request.maxTurns()) : 0;
        List<List<ChatMessage>> keptTurns = new ArrayList<>(turns.subList(keepFrom, turns.size()));

        List<ChatMessage> kept = flatten(systemMessages, keptTurns);
        int budget = request.maxApproxTokens();
        if (budget > 0) {
            kept = pruneToolResults(kept, request.retainRecentToolResults(), 600);
            // 整轮丢弃：只在还能保留至少一轮时执行，绝不把最近一轮丢掉
            while (estimate(kept) > budget && keptTurns.size() > 1) {
                keptTurns.remove(0);
                kept = flatten(systemMessages, keptTurns);
                kept = pruneToolResults(kept, request.retainRecentToolResults(), 600);
            }
            if (estimate(kept) > budget) {
                // 单轮本身仍然超预算：先保留最近两条的短摘要
                kept = pruneToolResults(kept, Math.min(request.retainRecentToolResults(), 2), 200);
            }
            if (estimate(kept) > budget) {
                // 仍然超预算时不再保留任何完整工具结果，否则上下文会超出模型窗口
                kept = pruneToolResults(kept, 0, 120);
            }
        }

        int afterTokens = estimate(kept);
        boolean changed = afterTokens < beforeTokens || kept.size() != messages.size();
        return new CompactedContext(List.copyOf(kept), changed, beforeTokens, afterTokens);
    }

    /**
     * 把系统消息前缀与轮次重新拼成消息列表；摘要式压缩共用同一套拼接方式。
     */
    static List<ChatMessage> flatten(List<ChatMessage> systemMessages,
                                     List<List<ChatMessage>> turns) {
        List<ChatMessage> merged = new ArrayList<>(systemMessages);
        for (List<ChatMessage> turn : turns) {
            merged.addAll(turn);
        }
        return merged;
    }

    /**
     * 把用户消息作为一轮起点分组；工具调用和结果天然落在同一轮内。
     */
    static List<List<ChatMessage>> groupIntoTurns(List<ChatMessage> messages) {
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

    /**
     * 裁剪较早的工具结果正文，保留最近 {@code retainRecent} 条不动的结果。
     */
    private List<ChatMessage> pruneToolResults(List<ChatMessage> messages, int retainRecent,
                                               int keepChars) {
        List<Integer> indexes = new ArrayList<>();
        for (int i = 0; i < messages.size(); i++) {
            if (messages.get(i) instanceof ToolExecutionResultMessage) {
                indexes.add(i);
            }
        }
        int pruneUntil = Math.max(0, indexes.size() - Math.max(retainRecent, 0));
        if (pruneUntil == 0) {
            return messages;
        }
        List<ChatMessage> pruned = new ArrayList<>(messages);
        for (int i = 0; i < pruneUntil; i++) {
            int index = indexes.get(i);
            ToolExecutionResultMessage original = (ToolExecutionResultMessage) pruned.get(index);
            String text = original.text();
            if (text == null || text.length() <= keepChars) {
                continue;
            }
            pruned.set(index, ToolExecutionResultMessage.from(original.id(), original.toolName(),
                    text.substring(0, Math.max(keepChars, 1)) + TOOL_RESULT_MARKER));
        }
        return pruned;
    }

    private int estimate(List<ChatMessage> messages) {
        return ChatMessageTokens.estimate(messages, estimator);
    }
}
