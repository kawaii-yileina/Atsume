package com.elaina.search.ai.trace;

import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.config.ai.LlmTraceProperties;
import com.elaina.search.service.ai.LlmCallLogService;

import dev.langchain4j.model.chat.listener.ChatModelListener;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 模型调用监听器工厂。
 *
 * 角色在建模时确定，监听器为每个角色生成独立实例，因此同一个配置被多个角色复用时
 * 也不会把调用记到错误角色上。模型实例由注册表按配置缓存，监听器随配置刷新重建。
 *
 * @author elaina
 */
@Component
@RequiredArgsConstructor
public class LlmCallRecorder {

    private final LlmCallLogService logService;

    private final LlmCallRedactor redactor;

    private final LlmTraceProperties properties;

    /**
     * 为指定角色创建监听器。
     */
    public ChatModelListener listener(LlmRole role) {
        return new LlmCallRecordingListener(logService, redactor, role, properties.isEnabled());
    }

    /**
     * 当前是否开启记录。
     */
    public boolean enabled() {
        return properties.isEnabled();
    }
}
