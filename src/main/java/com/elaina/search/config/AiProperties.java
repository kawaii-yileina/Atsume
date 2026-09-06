package com.elaina.search.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * AI 智能体配置（nexus.ai.*，全部可外部化；api-key 一律环境变量注入）
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "nexus.ai")
public class AiProperties {

    /**
     * AI 总开关（关闭时 /agent 提示不可用，/search 不受影响）
     */
    private boolean enabled = false;

    /**
     * OpenAI 兼容协议地址（如 https://open.bigmodel.cn/api/paas/v4）
     */
    private String baseUrl = "";

    /**
     * API Key（环境变量注入，禁止明文提交）
     */
    private String apiKey = "";

    /**
     * 模型名（默认智谱免费档 GLM-4-Flash，零成本跑通）
     */
    private String model = "glm-4-flash";

    /**
     * 会话记忆窗口（条数）
     */
    private int memoryWindow = 20;

    /**
     * 单轮对话工具调用上限（防 Agent 失控循环）
     */
    private int maxToolCalls = 8;

    /**
     * AI 接口限流：每维度每分钟次数
     */
    private int rateLimitPerMinute = 10;

    /**
     * Agent 对话限流常量（次/分钟，供控制器换算速率）
     */
    public static final double RATE_LIMIT_AGENT_PER_MINUTE = 10.0;
}
