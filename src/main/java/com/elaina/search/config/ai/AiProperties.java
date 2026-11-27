package com.elaina.search.config.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * AI 智能体配置（atsume.ai.*，全部可外部化；api-key 一律环境变量注入）
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.ai")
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
     * 上下文守卫：保留最近多少"轮"对话（以用户消息为一轮起点，整轮裁剪不拆散工具配对）
     */
    private int contextMaxTurns = 12;

    /**
     * 上下文守卫：近似 token 预算（字符数/2 估算），超出则继续丢弃最旧整轮
     */
    private int contextMaxTokens = 24000;

    /**
     * 单轮对话工具调用轮次上限（防 Agent 失控循环）；<=0 表示用框架默认
     */
    private int maxToolCalls = 15;

    /**
     * 推理模型兼容：解析 reasoning_content 到 thinking（对非推理模型无副作用）
     */
    private boolean returnThinking = true;

    /**
     * 推理模型兼容：多轮对话回传 reasoning_content（DeepSeek 等推理模型要求）
     */
    private boolean sendThinking = true;

    /**
     * 模型最大输出 token；<=0 表示用提供商默认
     */
    private int maxTokens = 0;

    /**
     * 同步对话超时（秒）
     */
    private long timeoutSeconds = 30;

    /**
     * 流式对话超时（秒）
     */
    private long streamingTimeoutSeconds = 60;

    /**
     * AI 接口限流：每维度每分钟次数
     */
    private int rateLimitPerMinute = 10;

    /**
     * Agent 对话限流常量（次/分钟，供控制器换算速率）
     */
    public static final double RATE_LIMIT_AGENT_PER_MINUTE = 10.0;
}
