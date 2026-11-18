package com.elaina.search.config.ai;

import lombok.Data;

/**
 * 单个 LLM 角色的配置（配置文件默认值）
 *
 * @author elaina
 */
@Data
public class LlmRoleConfig {

    /**
     * OpenAI 兼容 base-url（提供商）
     */
    private String baseUrl = "";

    private String apiKey = "";

    private String model = "";

    private double temperature = 0.2;

    private int maxTokens = 4096;

    private long timeoutSeconds = 120;
}
