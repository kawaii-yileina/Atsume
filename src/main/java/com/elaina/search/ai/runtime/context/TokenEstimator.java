package com.elaina.search.ai.runtime.context;

/**
 * 文本 token 估算器。
 *
 * 估算只用于上下文裁剪阈值，不用于计费：真实用量以模型返回的 {@code TokenUsage} 为准。
 * 抽成接口是为了让不同模型按实际分词比例替换实现。
 *
 * @author elaina
 */
@FunctionalInterface
public interface TokenEstimator {

    /**
     * 估算文本 token 数；null 或空文本返回 0。
     */
    int estimate(String text);
}
