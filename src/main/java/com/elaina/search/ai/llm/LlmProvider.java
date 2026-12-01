package com.elaina.search.ai.llm;

import com.elaina.search.ai.runtime.usage.ModelUsage;

/**
 * LLM 提供者 SPI（A4.1 §9.1）：屏蔽厂商差异，按角色调用
 * 可复用：任何需要「系统提示 + 用户提示 → 文本」的场景。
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

    /**
     * 单轮补全并返回真实用量。
     *
     * 默认实现只保证文本可用，用量为空；支持计量的供应商应覆盖本方法，
     * 让审核、摘要这类调用也能计入任务预算。
     */
    default Completion completeWithUsage(String systemPrompt, String userPrompt) {
        return new Completion(complete(systemPrompt, userPrompt), null);
    }

    /**
     * 单轮补全结果。
     *
     * 与只返回文本相比，这里保留供应商返回的真实用量；
     * 供应商未返回用量时为空，调用方不得用字符数反推。
     */
    record Completion(String text, ModelUsage usage) {

        public Completion {
            text = text == null ? "" : text;
            usage = usage == null ? ModelUsage.EMPTY : usage;
        }
    }
}
