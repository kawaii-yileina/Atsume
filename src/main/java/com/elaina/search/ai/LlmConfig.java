package com.elaina.search.ai;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import com.elaina.search.config.AiProperties;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * LangChain4j 模型装配：OpenAI 兼容协议（base-url 可切智谱/DeepSeek/Ollama，代码零绑定）
 * <p>不引入社区 starter，手动装配 Bean 保持与项目配置体系一致（设计文档 v1.3 §2.1）。</p>
 *
 * @author elaina
 */
@Configuration
@RequiredArgsConstructor
@Slf4j
public class LlmConfig {

    private final AiProperties aiProperties;

    /**
     * 聊天模型 Bean：仅在 nexus.ai.enabled=true 时装配
     */
    @Bean
    public ChatModel chatModel() {
        if (!aiProperties.isEnabled()) {
            return null;
        }
        log.info("LangChain4j model initialized, model={}, baseUrl={}", aiProperties.getModel(), aiProperties.getBaseUrl());
        return OpenAiChatModel.builder()
                .baseUrl(aiProperties.getBaseUrl())
                .apiKey(aiProperties.getApiKey())
                .modelName(aiProperties.getModel())
                .temperature(0.2)
                .timeout(Duration.ofSeconds(30))
                .build();
    }

    /**
     * 流式模型 Bean：/agent 会话 SSE 输出（与同步模型同配置）
     */
    @Bean
    public StreamingChatModel streamingChatModel() {
        if (!aiProperties.isEnabled()) {
            return null;
        }
        return OpenAiStreamingChatModel.builder()
                .baseUrl(aiProperties.getBaseUrl())
                .apiKey(aiProperties.getApiKey())
                .modelName(aiProperties.getModel())
                .temperature(0.2)
                .timeout(Duration.ofSeconds(60))
                .build();
    }
}
