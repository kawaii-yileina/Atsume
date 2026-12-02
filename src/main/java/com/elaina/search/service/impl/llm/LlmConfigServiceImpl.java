package com.elaina.search.service.impl.llm;
import com.elaina.search.exception.BusinessException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.elaina.search.ai.llm.LlmConfigChangedEvent;
import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.ai.llm.ResolvedLlmConfig;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.ai.AiProperties;
import com.elaina.search.config.ai.LlmProperties;
import com.elaina.search.config.ai.LlmRoleConfig;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.mapper.ai.LlmConfigMapper;
import com.elaina.search.model.dto.llm.LlmConfigUpdateRequest;
import com.elaina.search.model.entity.ai.LlmConfigEntity;
import com.elaina.search.model.vo.script.LlmConfigVO;
import com.elaina.search.script.crypto.CredentialCipher;
import com.elaina.search.service.llm.LlmConfigService;

import org.apache.commons.lang3.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * LLM 角色配置实现：优先级 DB 覆盖 > 配置文件角色 > atsume.ai 回退
 * 保存/重置后发布变更事件，注册表运行时刷新（不重启即可换模型/提供商）。
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class LlmConfigServiceImpl implements LlmConfigService {

    private final LlmConfigMapper llmConfigMapper;

    private final CredentialCipher credentialCipher;

    private final LlmProperties llmProperties;

    private final AiProperties aiProperties;

    private final ApplicationEventPublisher eventPublisher;

    @Override
    public ResolvedLlmConfig resolve(LlmRole role) {
        LlmConfigEntity row = selectByRole(role);
        if (row != null) {
            String apiKey = null;
            if (StringUtils.isNotBlank(row.getApiKeyCipher())) {
                try {
                    apiKey = credentialCipher.decrypt(row.getApiKeyCipher());
                } catch (RuntimeException e) {
                    log.warn("decrypt llm api key failed, role={}, reason={}", role.getValue(), e.getMessage());
                }
            }
            return new ResolvedLlmConfig(role, row.getBaseUrl(), apiKey, row.getModel(),
                    row.getTemperature() == null ? 0.2 : row.getTemperature().doubleValue(),
                    row.getMaxTokens() == null ? 4096 : row.getMaxTokens(),
                    row.getTimeoutSeconds() == null ? 120 : row.getTimeoutSeconds(),
                    row.getEnabled() == null || row.getEnabled(), "DB");
        }
        LlmRoleConfig file = roleConfig(role);
        if (file != null && StringUtils.isNotBlank(file.getBaseUrl()) && StringUtils.isNotBlank(file.getModel())) {
            return new ResolvedLlmConfig(role, file.getBaseUrl(), file.getApiKey(), file.getModel(),
                    file.getTemperature(), file.getMaxTokens(), file.getTimeoutSeconds(), true, "CONFIG");
        }
        // 回退 atsume.ai（保持既有单模型配置可用）
        return new ResolvedLlmConfig(role, aiProperties.getBaseUrl(), aiProperties.getApiKey(),
                aiProperties.getModel(),
                file == null ? 0.2 : file.getTemperature(),
                file == null ? 4096 : file.getMaxTokens(),
                file == null ? 120 : file.getTimeoutSeconds(),
                aiProperties.isEnabled(), "AI");
    }

    @Override
    @Transactional(readOnly = true)
    public List<LlmConfigVO> list() {
        List<LlmConfigVO> result = new ArrayList<>();
        for (LlmRole role : LlmRole.values()) {
            ResolvedLlmConfig config = resolve(role);
            result.add(LlmConfigVO.builder()
                    .role(role.getValue())
                    .roleText(role.getText())
                    .baseUrl(config.baseUrl())
                    .model(config.model())
                    .temperature(config.temperature())
                    .maxTokens(config.maxTokens())
                    .timeoutSeconds(config.timeoutSeconds())
                    .enabled(config.enabled())
                    .apiKeyMasked(mask(config.apiKey()))
                    .source(config.source())
                    .build());
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void save(LlmRole role, LlmConfigUpdateRequest request) {
        ThrowUtils.throwIf(role == null, ErrorCode.PARAMS_ERROR, "LLM 角色非法");
        ThrowUtils.throwIf(request == null, ErrorCode.PARAMS_ERROR, "配置不能为空");
        LlmConfigEntity existing = selectByRole(role);
        LlmConfigEntity entity = existing == null ? new LlmConfigEntity() : existing;
        entity.setRole(role.getValue());
        entity.setBaseUrl(StringUtils.trim(request.getBaseUrl()));
        entity.setModel(StringUtils.trim(request.getModel()));
        entity.setTemperature(BigDecimal.valueOf(request.getTemperature()));
        entity.setMaxTokens(request.getMaxTokens());
        entity.setTimeoutSeconds(request.getTimeoutSeconds());
        entity.setEnabled(request.getEnabled() == null || request.getEnabled());
        if (StringUtils.isNotBlank(request.getApiKey())) {
            ThrowUtils.throwIf(!credentialCipher.isEnabled(), ErrorCode.OPERATION_ERROR,
                    "服务端未配置加密密钥（atsume.script.credential-key），无法保存 API Key");
            entity.setApiKeyCipher(credentialCipher.encrypt(request.getApiKey().trim()));
        } else if (existing == null || StringUtils.isBlank(existing.getApiKeyCipher())) {
            throw new com.elaina.search.exception.BusinessException(
                    ErrorCode.PARAMS_ERROR, "首次配置必须提供 API Key");
        }
        if (existing == null) {
            llmConfigMapper.insert(entity);
        } else {
            llmConfigMapper.updateById(entity);
        }
        log.info("llm config saved, role={}, baseUrl={}, model={}", role.getValue(),
                entity.getBaseUrl(), entity.getModel());
        eventPublisher.publishEvent(new LlmConfigChangedEvent(role));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void reset(LlmRole role) {
        ThrowUtils.throwIf(role == null, ErrorCode.PARAMS_ERROR, "LLM 角色非法");
        llmConfigMapper.delete(new LambdaQueryWrapper<LlmConfigEntity>()
                .eq(LlmConfigEntity::getRole, role.getValue()));
        log.info("llm config reset to file default, role={}", role.getValue());
        eventPublisher.publishEvent(new LlmConfigChangedEvent(role));
    }

    private LlmConfigEntity selectByRole(LlmRole role) {
        return llmConfigMapper.selectOne(new LambdaQueryWrapper<LlmConfigEntity>()
                .eq(LlmConfigEntity::getRole, role.getValue()));
    }

    private LlmRoleConfig roleConfig(LlmRole role) {
        return llmProperties.getRoles() == null ? null : llmProperties.getRoles().get(role.getValue());
    }

    private String mask(String apiKey) {
        if (StringUtils.isBlank(apiKey)) {
            return "未配置";
        }
        if (apiKey.length() <= 4) {
            return "****";
        }
        return "****" + apiKey.substring(apiKey.length() - 4);
    }
}
