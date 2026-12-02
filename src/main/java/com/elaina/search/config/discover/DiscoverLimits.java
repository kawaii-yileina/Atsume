package com.elaina.search.config.discover;

/**
 * 发现页的内部固定参数。
 *
 * 刷新周期、抓取页数、排序先验和缓存有效期共同决定外部接口请求量，
 * 属于实现约束；是否允许后台刷新由 {@link DiscoverProperties} 控制。
 *
 * @author elaina
 */
public final class DiscoverLimits {

    /**
     * 发现页后台刷新间隔（毫秒）。
     *
     * 缓存本身按天过期，这里只决定应用运行期间多久检查一次缓存；
     * 用固定间隔而不是固定时刻，是因为桌面应用不保证凌晨开着。
     */
    public static final long REFRESH_INTERVAL_MILLIS = 3_600_000L;

    /**
     * 本季热门展示数量。
     */
    public static final int HOT_SIZE = 200;

    /**
     * 番剧放送表缓存有效期（秒），默认一天。
     */
    public static final long CACHE_TTL_SECONDS = 86_400L;

    /**
     * 请求 Bangumi 的超时时间（毫秒）。
     */
    public static final long REQUEST_TIMEOUT_MILLIS = 8_000L;

    /**
     * 影视最近更新的接口地址（非凡资源）。
     *
     * 接口按上架时间倒序返回全站内容，包含动漫和综艺；
     * 服务端按父分类过滤后只保留电影和连续剧。
     */
    public static final String DRAMA_API_URL = "https://cj.ffzyapi.com/api.php/provide/vod/";

    /**
     * 影视最近更新每次抓取的页数，每页 100 条。
     *
     * 单页里动漫和综艺占一半以上，抓两页才能凑出足够多的影视条目；
     * 再往上加只会拖慢刷新，对“最近更新”没有帮助。
     */
    public static final int DRAMA_FETCH_PAGES = 2;

    /**
     * 影视缓存有效期（秒）：影视更新频繁，一小时刷新一次足够新。
     */
    public static final long DRAMA_CACHE_TTL_SECONDS = 3_600L;

    /**
     * 往季番剧最早覆盖到哪一年。
     *
     * 更早的番数量很少，且和现在的条目结构不一致，列出 1990 年以前只会让筛选面板变长。
     */
    public static final int ARCHIVE_MIN_YEAR = 1990;

    /**
     * 首次进入往季页时，每个年份抓几页。
     *
     * 接口单页最多返回 20 条；先抓两页（约 40 部）足够首屏，
     * 用户点「显示更多」时再按页追加，避免一次把整年都拉下来。
     */
    public static final int ARCHIVE_INITIAL_PAGES = 2;

    /**
     * 往季每个年份最多抓几页。
     *
     * 10 页约 200 部，再多对逐年浏览意义不大，也容易让外部接口承担过多请求。
     */
    public static final int ARCHIVE_MAX_PAGES_PER_YEAR = 10;

    /**
     * 往季排序的先验分数。
     *
     * 评分人数很少的作品按这个分数“收缩”，避免 9.0 分 / 20 人评压过 8.0 分 / 5000 人评。
     * 7.0 接近 Bangumi 整体均分，用它作为先验不会明显抬高或压低整年榜单。
     */
    public static final double ARCHIVE_PRIOR_SCORE = 7.0;

    /**
     * 往季排序的先验人数，对应贝叶斯公式里的 m。
     *
     * m=300 时，300 人评的作品有一半权重来自自身评分；人数越少越接近先验分。
     */
    public static final int ARCHIVE_PRIOR_VOTES = 300;

    /**
     * 往季番剧缓存有效期（秒），默认一周。
     *
     * 往年数据不会每天变化，缓存久一点可以避免用户反复切换年份时重复请求。
     */
    public static final long ARCHIVE_CACHE_TTL_SECONDS = 604_800L;

    private DiscoverLimits() {
    }
}
