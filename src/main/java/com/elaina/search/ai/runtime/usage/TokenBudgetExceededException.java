package com.elaina.search.ai.runtime.usage;

/**
 * 任务 token 预算耗尽。
 *
 * 抛出时机是模型调用完成并计入用量之后，因此已经发生的那次调用仍会落库；
 * 调用方应停止后续模型调用并把任务标记为失败。
 *
 * @author elaina
 */
public class TokenBudgetExceededException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final long usedTokens;

    private final long limitTokens;

    public TokenBudgetExceededException(long usedTokens, long limitTokens) {
        super("本次任务已消耗 " + usedTokens + " token，超过上限 " + limitTokens
                + "；请缩小生成范围后重试，或调高任务预算");
        this.usedTokens = usedTokens;
        this.limitTokens = limitTokens;
    }

    public long usedTokens() {
        return usedTokens;
    }

    public long limitTokens() {
        return limitTokens;
    }
}
