package com.elaina.search.ai.llm;

/**
 * LLM 提供者 SPI（A4.1 §9.1）：屏蔽厂商差异，按角色调用
 * <p>可复用：任何需要"系统提示 + 用户提示 → 文本"的场景。</p>
 *
 * @author elaina
 */
public interface LlmProvider {

    /**
     * 实际使用的模型名
     */
    String modelName();

    /**
     * 是否可用（未配置/未启用时为 false，调用方应降级）
     */
    boolean available();

    /**
     * 单轮补全
     *
     * @param systemPrompt 系统提示
     * @param userPrompt   用户提示
     * @return 模型输出文本
     */
    String complete(String systemPrompt, String userPrompt);
}
