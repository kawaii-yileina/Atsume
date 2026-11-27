package com.elaina.search.ai.llm;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 脚本工坊 LLM 配置（atsume.llm.*）：按角色指定模型，留空则用 atsume.ai.model
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.llm")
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

    /**
     * 推理模型兼容：解析 reasoning_content 到 thinking（对非推理模型无副作用）
     */
    private boolean returnThinking = true;

    /**
     * 推理模型兼容：多轮对话回传 reasoning_content（DeepSeek 等推理模型要求）
     */
    private boolean sendThinking = true;
}
