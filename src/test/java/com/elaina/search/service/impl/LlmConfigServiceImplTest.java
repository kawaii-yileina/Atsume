package com.elaina.search.service.impl;
import com.elaina.search.service.impl.llm.LlmConfigServiceImpl;

import java.math.BigDecimal;

import com.elaina.search.ai.llm.LlmConfigChangedEvent;
import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.ai.llm.ResolvedLlmConfig;
import com.elaina.search.config.ai.AiProperties;
import com.elaina.search.config.ai.LlmProperties;
import com.elaina.search.config.ai.LlmRoleConfig;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.mapper.ai.LlmConfigMapper;
import com.elaina.search.model.dto.llm.LlmConfigUpdateRequest;
import com.elaina.search.model.entity.ai.LlmConfigEntity;
import com.elaina.search.script.crypto.CredentialCipher;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * LLM 配置服务测试：优先级（DB > 文件 > atsume.ai）、apiKey 解密、保存校验、变更事件
 *
 * @author elaina
 */
class LlmConfigServiceImplTest {

    private LlmConfigMapper mapper;

    private CredentialCipher cipher;

    private LlmProperties llmProperties;

    private AiProperties aiProperties;

    private ApplicationEventPublisher publisher;

    private LlmConfigServiceImpl service;

    @BeforeEach
    void setUp() {
        mapper = mock(LlmConfigMapper.class);
        cipher = mock(CredentialCipher.class);
        llmProperties = new LlmProperties();
        aiProperties = new AiProperties();
        publisher = mock(ApplicationEventPublisher.class);
        service = new LlmConfigServiceImpl(mapper, cipher, llmProperties, aiProperties, publisher);
    }

    @Test
    @DisplayName("无任何配置时回退 atsume.ai")
    void should_fallback_to_ai() {
        when(mapper.selectOne(any())).thenReturn(null);
        aiProperties.setEnabled(true);
        aiProperties.setBaseUrl("https://ai/v1");
        aiProperties.setApiKey("k");
        aiProperties.setModel("m");
        ResolvedLlmConfig config = service.resolve(LlmRole.DOCTOR);
        assertEquals("AI", config.source());
        assertEquals("m", config.model());
        assertTrue(config.usable());
    }

    @Test
    @DisplayName("配置文件角色优先于 atsume.ai 回退")
    void should_prefer_file_role() {
        when(mapper.selectOne(any())).thenReturn(null);
        LlmRoleConfig roleConfig = new LlmRoleConfig();
        roleConfig.setBaseUrl("https://file/v1");
        roleConfig.setModel("file-model");
        roleConfig.setApiKey("fk");
        llmProperties.getRoles().put("doctor", roleConfig);
        ResolvedLlmConfig config = service.resolve(LlmRole.DOCTOR);
        assertEquals("CONFIG", config.source());
        assertEquals("file-model", config.model());
    }

    @Test
    @DisplayName("DB 覆盖优先，且 apiKey 解密")
    void should_prefer_db_and_decrypt() {
        LlmConfigEntity row = new LlmConfigEntity();
        row.setRole("doctor");
        row.setBaseUrl("https://db/v1");
        row.setModel("db-model");
        row.setApiKeyCipher("cipher");
        row.setTemperature(BigDecimal.valueOf(0.3));
        row.setMaxTokens(200);
        row.setTimeoutSeconds(60);
        row.setEnabled(true);
        when(mapper.selectOne(any())).thenReturn(row);
        when(cipher.decrypt("cipher")).thenReturn("db-key");
        ResolvedLlmConfig config = service.resolve(LlmRole.DOCTOR);
        assertEquals("DB", config.source());
        assertEquals("db-key", config.apiKey());
        assertEquals(0.3, config.temperature());
    }

    @Test
    @DisplayName("首次保存必须提供 API Key")
    void should_require_api_key_on_first_save() {
        when(mapper.selectOne(any())).thenReturn(null);
        LlmConfigUpdateRequest request = new LlmConfigUpdateRequest();
        request.setBaseUrl("https://x/v1");
        request.setModel("m");
        request.setApiKey("");
        assertThrows(BusinessException.class, () -> service.save(LlmRole.DOCTOR, request));
    }

    @Test
    @DisplayName("保存成功后加密并发布变更事件")
    void should_encrypt_and_publish_on_save() {
        when(mapper.selectOne(any())).thenReturn(null);
        when(cipher.isEnabled()).thenReturn(true);
        when(cipher.encrypt("new-key")).thenReturn("cipher");
        LlmConfigUpdateRequest request = new LlmConfigUpdateRequest();
        request.setBaseUrl("https://x/v1");
        request.setModel("m");
        request.setApiKey("new-key");
        service.save(LlmRole.DOCTOR, request);
        verify(mapper).insert(any(LlmConfigEntity.class));
        verify(publisher).publishEvent(any(LlmConfigChangedEvent.class));
    }
}
