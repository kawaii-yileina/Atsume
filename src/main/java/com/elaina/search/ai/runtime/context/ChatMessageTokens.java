package com.elaina.search.ai.runtime.context;

import java.util.List;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;

/**
 * 消息级 token 估算：把不同消息类型里的可见文本拼出来再交给 {@link TokenEstimator}。
 *
 * 只统计文本，不统计图片附件；附件通常由模型侧单独计费，
 * 这里的目标是控制上下文体积，不是精确计费。
 *
 * @author elaina
 */
public final class ChatMessageTokens {

    private ChatMessageTokens() {
    }

    /**
     * 单条消息的估算 token。
     */
    public static int estimate(ChatMessage message, TokenEstimator estimator) {
        if (message == null || estimator == null) {
            return 0;
        }
        if (message instanceof SystemMessage systemMessage) {
            return estimator.estimate(systemMessage.text());
        }
        if (message instanceof UserMessage userMessage) {
            return estimator.estimate(userMessage.singleText());
        }
        if (message instanceof AiMessage aiMessage) {
            int tokens = estimator.estimate(aiMessage.text());
            if (aiMessage.hasToolExecutionRequests()) {
                for (var request : aiMessage.toolExecutionRequests()) {
                    tokens += estimator.estimate(request.name()) + estimator.estimate(request.arguments());
                }
            }
            return tokens;
        }
        if (message instanceof ToolExecutionResultMessage resultMessage) {
            return estimator.estimate(resultMessage.text());
        }
        return 0;
    }

    /**
     * 整段消息的估算 token。
     */
    public static int estimate(List<ChatMessage> messages, TokenEstimator estimator) {
        if (messages == null || messages.isEmpty()) {
            return 0;
        }
        int total = 0;
        for (ChatMessage message : messages) {
            total += estimate(message, estimator);
        }
        return total;
    }
}
