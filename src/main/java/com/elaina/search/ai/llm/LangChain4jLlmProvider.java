package com.elaina.search.ai.llm;

import java.util.List;

import com.elaina.search.ai.runtime.usage.ModelUsage;

import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;

/**
 * LangChain4j 实现的 LLM 提供者（OpenAI 兼容协议）
 *
 * @author elaina
 */
public class LangChain4jLlmProvider implements LlmProvider {

    private final ChatModel chatModel;

    private final String modelName;

    public LangChain4jLlmProvider(ChatModel chatModel, String modelName) {
        this.chatModel = chatModel;
        this.modelName = modelName;
    }

    @Override
    public String modelName() {
        return modelName;
    }

    @Override
    public boolean available() {
        return chatModel != null;
    }

    @Override
    public String complete(String systemPrompt, String userPrompt) {
        return completeWithUsage(systemPrompt, userPrompt).text();
    }

    @Override
    public Completion completeWithUsage(String systemPrompt, String userPrompt) {
        ChatResponse response = chatModel.chat(List.of(
                SystemMessage.from(systemPrompt), UserMessage.from(userPrompt)));
        return new Completion(response.aiMessage().text(),
                ModelUsage.from(response.tokenUsage()));
    }
}
