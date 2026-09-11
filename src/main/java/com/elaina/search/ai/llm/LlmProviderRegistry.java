package com.elaina.search.ai.llm;

import java.time.Duration;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

import com.elaina.search.service.LlmConfigService;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * LLM 提供者注册表（A4.1 §9.1）：按角色解析 provider/model，支持运行时刷新
 * <p>配置来源由 {@link LlmConfigService} 决定（DB 覆盖 > 配置文件 > nexus.ai）。
 * 管理员更新配置后发布 {@link LlmConfigChangedEvent}，本类监听并重建，**无需重启**。</p>
 *
 * @author elaina
 */
@Component
@Slf4j
public class LlmProviderRegistry {

    private final LlmConfigService llmConfigService;

    private volatile Map<LlmRole, LlmProvider> providers = Map.of();

    private volatile Map<LlmRole, dev.langchain4j.model.chat.ChatModel> chatModels = Map.of();

    public LlmProviderRegistry(LlmConfigService llmConfigService) {
        this.llmConfigService = llmConfigService;
        refresh();
    }

    /**
     * 配置变更后运行时刷新（换模型/换提供商不重启）
     */
    @EventListener
    public void onConfigChanged(LlmConfigChangedEvent event) {
        log.info("llm config changed, role={}, refreshing providers", event.role());
        refresh();
    }

    /**
     * 重建各角色提供者（线程安全）
     */
    public synchronized void refresh() {
        Map<LlmRole, LlmProvider> providerMap = new EnumMap<>(LlmRole.class);
        Map<LlmRole, dev.langchain4j.model.chat.ChatModel> modelMap = new EnumMap<>(LlmRole.class);
        Map<String, dev.langchain4j.model.chat.ChatModel> cache = new HashMap<>();
        for (LlmRole role : LlmRole.values()) {
            ResolvedLlmConfig config;
            try {
                config = llmConfigService.resolve(role);
            } catch (RuntimeException e) {
                log.warn("resolve llm config failed, role={}, reason={}", role.getValue(), e.getMessage());
                continue;
            }
            if (config == null || !config.usable()) {
                continue;
            }
            String cacheKey = config.baseUrl() + "|" + config.apiKey() + "|" + config.model()
                    + "|" + config.temperature() + "|" + config.maxTokens() + "|" + config.timeoutSeconds();
            dev.langchain4j.model.chat.ChatModel model = cache.computeIfAbsent(cacheKey, key -> buildModel(config));
            providerMap.put(role, new LangChain4jLlmProvider(model, config.model()));
            modelMap.put(role, model);
        }
        this.providers = Map.copyOf(providerMap);
        this.chatModels = Map.copyOf(modelMap);
        log.info("LlmProviderRegistry refreshed, availableRoles={}", providers.keySet());
    }

    /**
     * 取角色提供者；未配置/不可用返回 null
     */
    public LlmProvider get(LlmRole role) {
        return providers.get(role);
    }

    /**
     * 取角色底层 ChatModel（供带工具的 AiServices 使用）；不可用返回 null
     */
    public dev.langchain4j.model.chat.ChatModel getChatModel(LlmRole role) {
        return chatModels.get(role);
    }

    /**
     * 角色是否可用
     */
    public boolean available(LlmRole role) {
        LlmProvider provider = providers.get(role);
        return provider != null && provider.available();
    }

    private dev.langchain4j.model.chat.ChatModel buildModel(ResolvedLlmConfig config) {
        return dev.langchain4j.model.openai.OpenAiChatModel.builder()
                .baseUrl(config.baseUrl())
                .apiKey(config.apiKey())
                .modelName(config.model())
                .temperature(config.temperature())
                .maxTokens(config.maxTokens())
                .timeout(Duration.ofSeconds(config.timeoutSeconds()))
                .build();
    }
}
