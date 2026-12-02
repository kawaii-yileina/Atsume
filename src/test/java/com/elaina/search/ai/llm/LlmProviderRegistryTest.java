package com.elaina.search.ai.llm;

import com.elaina.search.ai.trace.LlmCallRecorder;
import com.elaina.search.config.ai.LlmProperties;
import com.elaina.search.service.llm.LlmConfigService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * LLM 提供者注册表测试：按角色解析、不可用角色跳过、运行时刷新（构造不触发真实网络）
 *
 * @author elaina
 */
class LlmProviderRegistryTest {

    private LlmConfigService configService;

    @BeforeEach
    void setUp() {
        configService = mock(LlmConfigService.class);
    }

    @Test
    @DisplayName("可用角色注册，不可用角色跳过；模型名来自配置")
    void should_register_only_usable_roles() {
        when(configService.resolve(LlmRole.DOCTOR)).thenReturn(new ResolvedLlmConfig(
                LlmRole.DOCTOR, "https://a/v1", "k", "doctor-model", 0.2, 100, 30, true, "CONFIG"));
        when(configService.resolve(LlmRole.REVIEWER)).thenReturn(new ResolvedLlmConfig(
                LlmRole.REVIEWER, "", "", "", 0.2, 100, 30, true, "AI"));
        when(configService.resolve(LlmRole.QUALITY)).thenReturn(new ResolvedLlmConfig(
                LlmRole.QUALITY, "https://a/v1", "k", "main-model", 0.2, 100, 30, true, "AI"));

        LlmProviderRegistry registry = new LlmProviderRegistry(configService, new LlmProperties(),
                mock(LlmCallRecorder.class));
        assertTrue(registry.available(LlmRole.DOCTOR));
        assertEquals("doctor-model", registry.get(LlmRole.DOCTOR).modelName());
        assertNotNull(registry.getChatModel(LlmRole.DOCTOR));
        assertFalse(registry.available(LlmRole.REVIEWER));
        assertNull(registry.get(LlmRole.REVIEWER));
    }

    @Test
    @DisplayName("配置变更后运行时刷新，模型即时切换（不重启）")
    void should_refresh_on_config_change() {
        when(configService.resolve(any())).thenReturn(new ResolvedLlmConfig(
                LlmRole.DOCTOR, "https://a/v1", "k", "model-v1", 0.2, 100, 30, true, "DB"));
        LlmProviderRegistry registry = new LlmProviderRegistry(configService, new LlmProperties(),
                mock(LlmCallRecorder.class));
        assertEquals("model-v1", registry.get(LlmRole.DOCTOR).modelName());

        when(configService.resolve(any())).thenReturn(new ResolvedLlmConfig(
                LlmRole.DOCTOR, "https://b/v1", "k2", "model-v2", 0.2, 100, 30, true, "DB"));
        registry.onConfigChanged(new LlmConfigChangedEvent(LlmRole.DOCTOR));
        assertEquals("model-v2", registry.get(LlmRole.DOCTOR).modelName());
    }
}
