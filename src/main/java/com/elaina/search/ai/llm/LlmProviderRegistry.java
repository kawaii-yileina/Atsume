package com.elaina.search.ai.llm;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import com.elaina.search.ai.trace.LlmCallRecorder;
import com.elaina.search.config.ai.LlmProperties;
import com.elaina.search.service.llm.LlmConfigService;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.listener.ChatModelListener;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * LLM 提供者注册表（A4.1 §9.1）：按角色解析 provider/model，支持运行时刷新
 * 配置来源由 {@link LlmConfigService} 决定（DB 覆盖 > 配置文件 > atsume.ai）。
 * 配置更新后发布 {@link LlmConfigChangedEvent}，本类监听并重建，**无需重启**。
 *
 * 构造阶段不刷新：解析配置会查数据库并创建 LangChain4j 模型，只有 AI 功能才需要。
 * 第一次使用时初始化，正常启动由后台预热完成。
 *
 * @author elaina
 */
@Component
@Slf4j
public class LlmProviderRegistry {

    private final LlmConfigService llmConfigService;

    private final LlmProperties llmProperties;

    /**
     * 模型调用审计；只负责给新建的模型挂监听器，记录异常不会影响模型调用。
     */
    private final LlmCallRecorder callRecorder;

    private volatile Map<LlmRole, LlmProvider> providers = Map.of();

    private volatile Map<LlmRole, ChatModel> chatModels = Map.of();

    /**
     * 流式模型缓存，AI 助手对话需要边生成边推送给前端。
     */
    private volatile Map<LlmRole, StreamingChatModel> streamingModels = Map.of();

    private volatile boolean initialized = false;

    public LlmProviderRegistry(LlmConfigService llmConfigService, LlmProperties llmProperties,
                               LlmCallRecorder callRecorder) {
        this.llmConfigService = llmConfigService;
        this.llmProperties = llmProperties;
        this.callRecorder = callRecorder;
    }

    /**
     * 启动预热：在后台解析配置并建好模型，用户第一次用 AI 时不用等。
     */
    public void warmUp() {
        ensureInitialized();
    }

    private void ensureInitialized() {
        if (initialized) {
            return;
        }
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
        Map<LlmRole, ChatModel> modelMap = new EnumMap<>(LlmRole.class);
        Map<LlmRole, StreamingChatModel> streamingMap = new EnumMap<>(LlmRole.class);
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
            // 每个角色必须各自持有模型实例：监听器按角色绑定，同一配置被多个角色复用时
            // 共享实例会把调用记到先建角色的名下。
            try {
                ChatModel model = buildModel(config, listenersFor(role));
                StreamingChatModel streamingModel = buildStreamingModel(config, listenersFor(role));
                providerMap.put(role, new LangChain4jLlmProvider(model, config.model()));
                modelMap.put(role, model);
                streamingMap.put(role, streamingModel);
            } catch (RuntimeException e) {
                // 单个角色配置错误不能影响其他角色，配置改回正确值后再次刷新即可恢复。
                log.warn("build llm model failed, role={}, baseUrl={}, reason={}",
                        role.getValue(), config.baseUrl(), e.getMessage());
            }
        }
        this.providers = Map.copyOf(providerMap);
        this.chatModels = Map.copyOf(modelMap);
        this.streamingModels = Map.copyOf(streamingMap);
        this.initialized = true;
        log.info("LlmProviderRegistry refreshed, availableRoles={}", providers.keySet());
    }

    /**
     * 取角色提供者；未配置/不可用返回 null
     */
    public LlmProvider get(LlmRole role) {
        ensureInitialized();
        return providers.get(role);
    }

    /**
     * 取角色底层 ChatModel（供带工具的 AiServices 使用）；不可用返回 null
     */
    public ChatModel getChatModel(LlmRole role) {
        ensureInitialized();
        return chatModels.get(role);
    }

    /**
     * 取角色底层流式模型（供 AI 助手 SSE 对话使用）；不可用返回 null。
     */
    public StreamingChatModel getStreamingChatModel(LlmRole role) {
        ensureInitialized();
        return streamingModels.get(role);
    }

    /**
     * 角色是否可用
     */
    public boolean available(LlmRole role) {
        ensureInitialized();
        LlmProvider provider = providers.get(role);
        return provider != null && provider.available();
    }

    private ChatModel buildModel(ResolvedLlmConfig config, List<ChatModelListener> listeners) {
        return ChatModelFactory.buildChatModel(config.baseUrl(), config.apiKey(), config.model(),
                config.temperature(), config.maxTokens(), config.timeoutSeconds(),
                llmProperties.isReturnThinking(), llmProperties.isSendThinking(), listeners);
    }

    private StreamingChatModel buildStreamingModel(ResolvedLlmConfig config,
                                                   List<ChatModelListener> listeners) {
        return ChatModelFactory.buildStreamingChatModel(config.baseUrl(), config.apiKey(), config.model(),
                config.temperature(), config.maxTokens(), config.timeoutSeconds(),
                llmProperties.isReturnThinking(), llmProperties.isSendThinking(), listeners);
    }

    /**
     * 每个角色一个审计监听器；关闭审计或监听器创建失败时返回空列表，模型仍可正常创建。
     */
    private List<ChatModelListener> listenersFor(LlmRole role) {
        if (callRecorder == null || !callRecorder.enabled()) {
            return List.of();
        }
        ChatModelListener listener = callRecorder.listener(role);
        if (listener == null) {
            return List.of();
        }
        List<ChatModelListener> listeners = new ArrayList<>(1);
        listeners.add(listener);
        return listeners;
    }
}
