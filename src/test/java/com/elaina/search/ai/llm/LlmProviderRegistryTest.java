package com.elaina.search.ai.llm;

import com.elaina.search.config.AiProperties;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * LLM 提供者注册表测试（构造不触发网络）
 *
 * @author elaina
 */
class LlmProviderRegistryTest {

    @Test
    @DisplayName("AI 未启用时注册表为空，各角色不可用")
    void should_be_empty_when_ai_disabled() {
        LlmProviderRegistry registry = new LlmProviderRegistry(new AiProperties(), new LlmProperties());
        assertFalse(registry.available(LlmRole.DOCTOR));
        assertNull(registry.get(LlmRole.DOCTOR));
    }

    @Test
    @DisplayName("启用后按角色解析模型名，未配置角色回退主模型")
    void should_resolve_models_per_role() {
        AiProperties aiProperties = new AiProperties();
        aiProperties.setEnabled(true);
        aiProperties.setBaseUrl("https://example.com/v1");
        aiProperties.setApiKey("test-key");
        aiProperties.setModel("main-model");

        LlmProperties llmProperties = new LlmProperties();
        llmProperties.setDoctorModel("doctor-model");

        LlmProviderRegistry registry = new LlmProviderRegistry(aiProperties, llmProperties);
        assertTrue(registry.available(LlmRole.DOCTOR));
        assertEquals("doctor-model", registry.get(LlmRole.DOCTOR).modelName());
        assertEquals("main-model", registry.get(LlmRole.REVIEWER).modelName());
        assertEquals("main-model", registry.get(LlmRole.QUALITY).modelName());
    }
}
