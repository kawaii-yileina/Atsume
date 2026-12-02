package com.elaina.search.config.search.limits;

import java.util.List;

/**
 * 番剧元数据与弹幕的内部固定参数。
 *
 * 请求超时、条数上限和数据源地址属于实现细节，不对外开放修改；
 * 用户开关仍在 {@link AnimeProperties}。
 *
 * @author elaina
 */
public final class AnimeLimits {

    /**
     * Bangumi 元数据请求超时（毫秒）。
     */
    public static final long METADATA_TIMEOUT_MILLIS = 6_000L;

    /**
     * 弹弹play 弹幕请求超时（毫秒）。
     */
    public static final long DANMAKU_TIMEOUT_MILLIS = 6_000L;

    /**
     * 吐槽单次请求的硬上限，防止前端传入过大的 limit。
     */
    public static final int COMMENT_MAX_LIMIT = 50;

    /**
     * 单集 B 站弹幕条数上限，防止热门集把内存和渲染压垮。
     */
    public static final int BILIBILI_COMMENT_LIMIT = 8_000;

    /**
     * bangumi-data 的年份/月份分片地址，按顺序尝试。
     *
     * 这个数据集把 Bangumi 条目和 B 站 season_id 对起来，避免调用会被风控的
     * B 站搜索接口。优先用 jsDelivr，失败再回源 GitHub。
     */
    public static final List<String> BANGUMI_DATA_BASE_URLS = List.of(
            "https://fastly.jsdelivr.net/gh/bangumi-data/bangumi-data@master/data/items",
            "https://gcore.jsdelivr.net/gh/bangumi-data/bangumi-data@master/data/items",
            "https://cdn.jsdelivr.net/gh/bangumi-data/bangumi-data@master/data/items",
            "https://raw.githubusercontent.com/bangumi-data/bangumi-data/master/data/items");

    private AnimeLimits() {
    }
}
