package com.elaina.search.ai.runtime.usage;

import dev.langchain4j.model.openai.OpenAiTokenUsage;
import dev.langchain4j.model.output.TokenUsage;

/**
 * 一次模型调用的真实用量。
 *
 * langchain4j 的 {@link TokenUsage} 只保证输入、输出和总量；OpenAI 兼容实现额外提供缓存命中数量，
 * 这里统一抽象成与供应商无关的结构。供应商没有上报的字段保持 0。
 *
 * @param inputTokens      输入 token（包含缓存命中部分）
 * @param outputTokens     输出 token
 * @param totalTokens      输入 + 输出
 * @param cacheReadTokens  命中前缀缓存的输入 token
 * @param cacheWriteTokens 写入缓存的 token（当前供应商不上报时为 0）
 * @author elaina
 */
public record ModelUsage(int inputTokens, int outputTokens, int totalTokens,
                         int cacheReadTokens, int cacheWriteTokens) {

    /**
     * 空用量：用于没有发生模型调用或供应商未返回用量的场景。
     */
    public static final ModelUsage EMPTY = new ModelUsage(0, 0, 0, 0, 0);

    /**
     * 把框架用量转换为统一结构；null 或字段缺失按 0 处理。
     */
    public static ModelUsage from(TokenUsage usage) {
        if (usage == null) {
            return EMPTY;
        }
        int input = positive(usage.inputTokenCount());
        int output = positive(usage.outputTokenCount());
        int total = positive(usage.totalTokenCount());
        if (total <= 0) {
            total = input + output;
        }
        int cacheRead = openAiCacheRead(usage);
        return new ModelUsage(input, output, total, cacheRead, 0);
    }

    /**
     * 合并多轮调用的用量；字段逐项相加，避免用总量反推导致缓存字段失真。
     */
    public ModelUsage plus(ModelUsage other) {
        if (other == null) {
            return this;
        }
        return new ModelUsage(
                inputTokens + other.inputTokens,
                outputTokens + other.outputTokens,
                totalTokens + other.totalTokens,
                cacheReadTokens + other.cacheReadTokens,
                cacheWriteTokens + other.cacheWriteTokens);
    }

    /**
     * 是否没有任何有效用量。
     */
    public boolean isEmpty() {
        return inputTokens <= 0 && outputTokens <= 0 && totalTokens <= 0;
    }

    /**
     * 实际计费的输入 token（扣除缓存命中部分），用于成本估算。
     */
    public int billedInputTokens() {
        return Math.max(inputTokens - cacheReadTokens, 0);
    }

    private static int positive(Integer value) {
        return value == null || value < 0 ? 0 : value;
    }

    /**
     * OpenAI 兼容实现把缓存命中放在 inputTokensDetails.cachedTokens。
     */
    private static int openAiCacheRead(TokenUsage usage) {
        if (usage instanceof OpenAiTokenUsage openAiUsage
                && openAiUsage.inputTokensDetails() != null) {
            return positive(openAiUsage.inputTokensDetails().cachedTokens());
        }
        return 0;
    }
}
