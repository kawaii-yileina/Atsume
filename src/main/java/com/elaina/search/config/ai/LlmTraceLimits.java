package com.elaina.search.config.ai;

/**
 * 模型调用审计的内部固定参数。
 *
 * 审计记录保留天数只影响启动时的历史清理，属于数据治理约束。
 *
 * @author elaina
 */
public final class LlmTraceLimits {

    /**
     * 历史记录保留天数；小于等于 0 表示不自动清理。
     */
    public static final int RETENTION_DAYS = 30;

    private LlmTraceLimits() {
    }
}
