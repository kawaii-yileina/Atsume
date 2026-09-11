package com.elaina.search.ai.llm;

import java.time.Duration;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

import com.elaina.search.config.AiProperties;

import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * LLM 提供者注册表（A4.1 §9.1）：按角色提供模型，相同模型名复用同一实例
 * <p>未启用 AI 或未配置密钥时注册表为空，调用方通过 {@link #available} 降级。</p>
 *
 * @author elaina
 */
@Component
@Slf4j
public class LlmProviderRegistry {

    private final Map<LlmRole, LlmProvider> providers;

    public LlmProviderRegistry(AiProperties aiProperties, LlmProperties llmProperties) {
        Map<LlmRole, LlmProvider> map = new EnumMap<>(LlmRole.class);
        if (aiProperties.isEnabled() && StrUtil.isNotBlank(aiProperties.getApiKey())) {
            Map<String, dev.langchain4j.model.chat.ChatModel> modelCache = new HashMap<>();
            for (LlmRole role : LlmRole.values()) {
                String modelName = resolveModel(role, aiProperties, llmProperties);
                dev.langchain4j.model.chat.ChatModel model = modelCache.computeIfAbsent(
                        modelName, name -> buildModel(name, aiProperties, llmProperties));
                map.put(role, new LangChain4jLlmProvider(model, modelName));
            }
        }
        this.providers = Map.copyOf(map);
        log.info("LlmProviderRegistry initialized, roles={}", providers.keySet());
    }

    /**
     * 取角色提供者；未启用返回 null
     */
    public LlmProvider get(LlmRole role) {
        return providers.get(role);
    }

    /**
     * 角色是否可用
     */
    public boolean available(LlmRole role) {
        LlmProvider provider = providers.get(role);
        return provider != null && provider.available();
    }

    private String resolveModel(LlmRole role, AiProperties aiProperties, LlmProperties llmProperties) {
        String configured = switch (role) {
            case DOCTOR -> llmProperties.getDoctorModel();
            case REVIEWER -> llmProperties.getReviewerModel();
            case QUALITY -> llmProperties.getQualityModel();
        };
        return StrUtil.isNotBlank(configured) ? configured.trim() : aiProperties.getModel();
    }

    private dev.langchain4j.model.chat.ChatModel buildModel(String modelName, AiProperties aiProperties,
                                                            LlmProperties llmProperties) {
        return dev.langchain4j.model.openai.OpenAiChatModel.builder()
                .baseUrl(aiProperties.getBaseUrl())
                .apiKey(aiProperties.getApiKey())
                .modelName(modelName)
                .temperature(llmProperties.getTemperature())
                .maxTokens(llmProperties.getMaxTokens())
                .timeout(Duration.ofSeconds(llmProperties.getTimeoutSeconds()))
                .build();
    }
}
