package com.elaina.search.config.search.limits;

/**
 * 网页 AI 重排的内部固定参数。
 *
 * 候选规模、正文截断和超时共同决定重排的时延与费用，
 * 属于实现约束，不对外开放修改。
 *
 * @author elaina
 */
public final class RerankLimits {

    /**
     * 重排后保留的结果条数。
     */
    public static final int TOP_N = 10;

    /**
     * 单条候选送模型的正文最大字符数。
     */
    public static final int CONTENT_MAX_CHARS = 1_500;

    /**
     * 单条候选抓取的响应体上限（字节）。
     */
    public static final int CONTENT_MAX_BYTES = 512 * 1024;

    /**
     * 候选正文抓取超时（毫秒）。
     */
    public static final long CONTENT_TIMEOUT_MILLIS = 5_000L;

    private RerankLimits() {
    }
}
