package com.elaina.search.config.search.limits;

/**
 * 搜索质量检查的内部固定参数。
 *
 * 死链探测要在首屏时延内完成，超时和预算属于硬性约束，
 * 用户只能开关功能，不能调整时间。
 *
 * @author elaina
 */
public final class QualityLimits {

    /**
     * 单条死链探测超时（毫秒）：超时视为“未确认失效”，保留结果。
     */
    public static final long DEAD_LINK_TIMEOUT_MILLIS = 300L;

    /**
     * 单页死链探测总预算（毫秒）：超过预算不再等待，未完成的按“未失效”处理。
     */
    public static final long DEAD_LINK_BUDGET_MILLIS = 500L;

    private QualityLimits() {
    }
}
