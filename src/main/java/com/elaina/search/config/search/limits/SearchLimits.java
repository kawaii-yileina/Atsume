package com.elaina.search.config.search.limits;

/**
 * 聚合搜索的内部固定参数。
 *
 * 这些值决定单次搜索的时延和结果规模，属于产品行为的一部分，
 * 不对外开放修改；需要调整时直接修改常量并补充测试。
 *
 * @author elaina
 */
public final class SearchLimits {

    /**
     * 聚合搜索整体超时（毫秒）：单源超时即降级为空结果，不拖垮整次聚合。
     */
    public static final long AGGREGATE_TIMEOUT_MILLIS = 3_000L;

    /**
     * 聚合时每个网页引擎取的条数。
     */
    public static final int WEB_RESULT_SIZE = 10;

    /**
     * 聚合时图片源取的条数。
     */
    public static final int PICTURE_PAGE_SIZE = 10;

    /**
     * 热词与相关搜索的统计窗口（天）。
     */
    public static final int HOT_WINDOW_DAYS = 30;

    /**
     * 每个用户最多保留的历史条数。
     */
    public static final int HISTORY_MAX_PER_USER = 100;

    /**
     * 脚本源连续失败达到该次数后暂时跳过。
     */
    public static final int FAILURE_SKIP_THRESHOLD = 3;

    /**
     * 被降级脚本的冷却时间（分钟）。
     */
    public static final int FAILURE_SKIP_COOLDOWN_MINUTES = 10;

    private SearchLimits() {
    }
}
