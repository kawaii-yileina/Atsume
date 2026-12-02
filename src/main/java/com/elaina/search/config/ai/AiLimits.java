package com.elaina.search.config.ai;

/**
 * AI 对话的内部固定参数。
 *
 * 上下文窗口和工具轮次决定单次对话的成本与失控风险，
 * 属于实现约束；AI 提供商地址与模型由 {@link AiProperties} 或角色配置决定。
 *
 * @author elaina
 */
public final class AiLimits {

    /**
     * 上下文守卫：保留最近多少“轮”对话（以用户消息为一轮起点，整轮裁剪不拆散工具配对）。
     */
    public static final int CONTEXT_MAX_TURNS = 12;

    /**
     * 上下文守卫：近似 token 预算（字符数/2 估算），超出则继续丢弃最旧整轮。
     */
    public static final int CONTEXT_MAX_TOKENS = 24_000;

    /**
     * 单轮对话工具调用轮次上限（防 Agent 失控循环）。
     */
    public static final int MAX_TOOL_CALLS = 15;

    private AiLimits() {
    }
}
