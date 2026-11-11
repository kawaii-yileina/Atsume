package com.elaina.search.ai.llm;

import java.time.Duration;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;

/**
 * OpenAI 兼容模型的统一构建工厂统一开启推理模型兼容（{@code returnThinking}/{@code sendThinking}）：
 * 避免推理模型把回答放进 reasoning_content 导致 content 为空，以及多轮工具调用时
 * reasoning_content 丢失（DeepSeek 等要求回传）。对非推理模型无副作用。</p>
 *
 * @author elaina
 */
public final class ChatModelFactory {

    /**
     * 瞬时错误重试次数
     */
    private static final int TRANSIENT_RETRIES = 2;

    private ChatModelFactory() {
    }

    /**
     * 构建同步聊天模型
     */
    public static ChatModel buildChatModel(String baseUrl, String apiKey, String model,
                                           double temperature, int maxTokens, long timeoutSeconds,
                                           boolean returnThinking, boolean sendThinking) {
        OpenAiChatModel.OpenAiChatModelBuilder builder = OpenAiChatModel.builder()
                .baseUrl(baseUrl)
                .apiKey(apiKey)
                .modelName(model)
                .temperature(temperature)
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .maxRetries(TRANSIENT_RETRIES);
        applyOptional(builder, maxTokens, returnThinking, sendThinking);
        return builder.build();
    }

    /**
     * 构建流式聊天模型
     */
    public static StreamingChatModel buildStreamingChatModel(String baseUrl, String apiKey, String model,
                                                             double temperature, int maxTokens, long timeoutSeconds,
                                                             boolean returnThinking, boolean sendThinking) {
        OpenAiStreamingChatModel.OpenAiStreamingChatModelBuilder builder = OpenAiStreamingChatModel.builder()
                .baseUrl(baseUrl)
                .apiKey(apiKey)
                .modelName(model)
                .temperature(temperature)
                .timeout(Duration.ofSeconds(timeoutSeconds));
        if (maxTokens > 0) {
            builder.maxTokens(maxTokens);
        }
        if (returnThinking) {
            builder.returnThinking(true);
        }
        if (sendThinking) {
            builder.sendThinking(true);
        }
        return builder.build();
    }

    private static void applyOptional(OpenAiChatModel.OpenAiChatModelBuilder builder, int maxTokens,
                                      boolean returnThinking, boolean sendThinking) {
        if (maxTokens > 0) {
            builder.maxTokens(maxTokens);
        }
        if (returnThinking) {
            builder.returnThinking(true);
        }
        if (sendThinking) {
            builder.sendThinking(true);
        }
    }
}
