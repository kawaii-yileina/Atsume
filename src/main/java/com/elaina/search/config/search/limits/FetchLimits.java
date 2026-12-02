package com.elaina.search.config.search.limits;

/**
 * AI 侦察抓取的内部固定参数。
 *
 * 抓取超时和响应体上限决定探查成本，属于实现约束；
 * 是否允许任意公网域名由 {@link FetchProperties} 控制。
 *
 * @author elaina
 */
public final class FetchLimits {

    /**
     * 单次抓取响应体上限（字节）。
     */
    public static final int MAX_BODY_SIZE = 2 * 1024 * 1024;

    /**
     * 抓取连接/读取超时（毫秒）。
     */
    public static final long TIMEOUT_MILLIS = 10_000L;

    private FetchLimits() {
    }
}
