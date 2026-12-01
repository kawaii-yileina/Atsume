package com.elaina.search.ai.runtime.usage;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 单任务 token 预算。
 *
 * 只统计供应商真实返回的用量，不做字符数估算；limit 小于等于 0 表示不限制。
 * 同一个任务的多轮生成共用一个实例，避免每轮各自重置预算。
 *
 * @author elaina
 */
public final class TaskTokenBudget {

    /**
     * 不限制用量的预算值。
     */
    public static final long UNLIMITED = 0L;

    private final long limitTokens;

    private final AtomicLong usedTokens = new AtomicLong();

    public TaskTokenBudget(long limitTokens) {
        this.limitTokens = Math.max(limitTokens, 0);
    }

    /**
     * 计入一次模型调用；超限时抛出 {@link TokenBudgetExceededException}。
     */
    public void consume(ModelUsage usage) {
        if (usage == null || usage.isEmpty()) {
            return;
        }
        long current = usedTokens.addAndGet(effectiveTotal(usage));
        if (limited() && current > limitTokens) {
            throw new TokenBudgetExceededException(current, limitTokens);
        }
    }

    /**
     * 是否设置了上限。
     */
    public boolean limited() {
        return limitTokens > 0;
    }

    public long usedTokens() {
        return usedTokens.get();
    }

    public long limitTokens() {
        return limitTokens;
    }

    /**
     * 剩余可用 token；不限制时返回 {@link Long#MAX_VALUE}。
     */
    public long remainingTokens() {
        return limited() ? Math.max(limitTokens - usedTokens.get(), 0) : Long.MAX_VALUE;
    }

    private long effectiveTotal(ModelUsage usage) {
        if (usage.totalTokens() > 0) {
            return usage.totalTokens();
        }
        return (long) usage.inputTokens() + usage.outputTokens();
    }
}
