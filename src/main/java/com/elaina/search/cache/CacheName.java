package com.elaina.search.cache;

import java.time.Duration;

/**
 * 全部业务缓存的名称与容量策略。
 *
 * 缓存的时间与容量属于内部实现参数，集中在这里维护，不再散落在各个
 * Properties 类里。业务代码只通过名称取用缓存，不关心底层实现。
 *
 * @author elaina
 */
public enum CacheName {

    /**
     * 作品详情，单条可能很大，按估算字节数限制。
     */
    WORK_DETAIL(CachePolicy.weighted(Duration.ofDays(1), 12L * 1024 * 1024,
            CachePolicy.WeightMode.TEXT)),

    /**
     * 作品聚合来源，体积较大但变化不频繁。
     */
    WORK_GROUP(CachePolicy.weighted(Duration.ofDays(1), 4L * 1024 * 1024,
            CachePolicy.WeightMode.TEXT)),

    /**
     * 作品聚合来源的短期缓存，避免频繁请求源站。
     */
    WORK_SOURCE_GROUP(CachePolicy.weighted(Duration.ofSeconds(120), 4L * 1024 * 1024,
            CachePolicy.WeightMode.TEXT)),

    /**
     * Bangumi 搜索、条目和标签元数据。
     */
    ANIME_METADATA(CachePolicy.entries(Duration.ofDays(1), 2_000)),

    /**
     * Bangumi 吐槽，按页缓存。
     */
    ANIME_COMMENT(CachePolicy.entries(Duration.ofMinutes(10), 4_000)),

    /**
     * Bangumi 角色表，变动很少。
     */
    ANIME_CHARACTER(CachePolicy.entries(Duration.ofDays(1), 1_000)),

    /**
     * 弹弹play 弹幕查询结果。
     */
    DANMAKU_QUERY(CachePolicy.entries(Duration.ofMinutes(10), 500)),

    /**
     * 弹弹play 番剧信息。
     */
    DANMAKU_BANGUMI(CachePolicy.entries(Duration.ofDays(1), 300)),

    /**
     * bangumi-data 年月分片，数据每周更新一次。
     */
    BILIBILI_MONTH_ARCHIVE(CachePolicy.entries(Duration.ofDays(7), 48)),

    /**
     * B 站分集列表。
     */
    BILIBILI_SEASON(CachePolicy.entries(Duration.ofDays(1), 400)),

    /**
     * B 站单集弹幕。
     */
    BILIBILI_COMMENT(CachePolicy.entries(Duration.ofMinutes(10), 300)),

    /**
     * Bangumi 条目到 B 站 seasonId 的映射，基本不变。
     */
    BILIBILI_SEASON_ID(CachePolicy.entries(Duration.ofDays(7), 1_000)),

    /**
     * 网页搜索引擎单次抓取结果。
     */
    WEB_SEARCH_RESULT(CachePolicy.entries(Duration.ofMinutes(5), 1_000)),

    /**
     * 死链探测结论。
     */
    DEAD_LINK(CachePolicy.entries(Duration.ofMinutes(30), 5_000)),

    /**
     * 脚本出网响应，单条可能很大，按估算字节数限制。
     */
    SCRIPT_RESPONSE(CachePolicy.weighted(Duration.ofMinutes(5), 24L * 1024 * 1024,
            CachePolicy.WeightMode.SELF_REPORTED)),

    /**
     * 热词与相关搜索统计结果。
     */
    HOT_KEYWORD(CachePolicy.entries(Duration.ofMinutes(10), 128));

    private final CachePolicy policy;

    CacheName(CachePolicy policy) {
        this.policy = policy;
    }

    public CachePolicy policy() {
        return policy;
    }
}
