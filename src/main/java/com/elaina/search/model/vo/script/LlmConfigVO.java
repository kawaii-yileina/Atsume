package com.elaina.search.model.vo.script;

import java.io.Serializable;

import lombok.Builder;
import lombok.Getter;

/**
 * LLM 角色配置视图（API Key 脱敏，绝不回传明文）
 *
 * @author elaina
 */
@Getter
@Builder
public class LlmConfigVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String role;

    private String roleText;

    private String baseUrl;

    private String model;

    private double temperature;

    private int maxTokens;

    private long timeoutSeconds;

    private boolean enabled;

    /**
     * 脱敏后的 API Key 提示（如 ****abcd / 未配置）
     */
    private String apiKeyMasked;

    /**
     * 来源：DB / CONFIG / AI
     */
    private String source;
}
