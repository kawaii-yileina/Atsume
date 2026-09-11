package com.elaina.search.ai.llm;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 脚本工坊 LLM 配置（nexus.llm.*）：按角色指定模型，留空则用 nexus.ai.model
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "nexus.llm")
public class LlmProperties {

    /**
     * 生成/修订模型（建议能力最强）
     */
    private String doctorModel = "";

    /**
     * 安全审核模型（建议与生成模型不同，保证独立视角）
     */
    private String reviewerModel = "";

    /**
     * 质量评估模型
     */
    private String qualityModel = "";

    private double temperature = 0.2;

    private int maxTokens = 4096;

    private long timeoutSeconds = 120;
}
