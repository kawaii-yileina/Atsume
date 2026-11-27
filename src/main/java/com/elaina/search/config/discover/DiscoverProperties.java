package com.elaina.search.config.discover;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 发现页配置。
 *
 * 放送表每天刷新一次即可，刷新失败不影响已经落盘的旧数据。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.discover")
public class DiscoverProperties {

    /**
     * 是否允许后台刷新发现页数据。
     */
    private boolean enabled = true;

    /**
     * 本季热门展示数量。
     */
    private int hotSize = 200;

    /**
     * 缓存有效期（秒），默认一天。
     */
    private long cacheTtlSeconds = 86_400;

    /**
     * 请求 Bangumi 的超时时间（毫秒）。
     */
    private long requestTimeoutMillis = 8_000;

    /**
     * 后台检查间隔（毫秒）。命中过期缓存时才真正发请求。
     */
    private long refreshIntervalMillis = 3_600_000L;

    /**
     * 影视最近更新的接口地址（非凡资源）。
     *
     * 接口按上架时间倒序返回全站内容，包含动漫和综艺；
     * 服务端按父分类过滤后只保留电影和连续剧。
     */
    private String dramaApiUrl = "https://cj.ffzyapi.com/api.php/provide/vod/";

    /**
     * 影视最近更新每次抓取的页数，每页 100 条。
     *
     * 单页里动漫和综艺占一半以上，抓两页才能凑出足够多的影视条目；
     * 再往上加只会拖慢刷新，对“最近更新”没有帮助。
     */
    private int dramaFetchPages = 2;

    /**
     * 影视缓存的单独有效期（秒）。
     *
     * 影视更新频繁，不能沿用番剧的一整天；一小时刷新一次足够新，
     * 也不会让外部接口承担过多请求。
     */
    private long dramaCacheTtlSeconds = 3_600;

    /**
     * 往季番剧的检索接口。
     *
     * 放送表只提供当季，往季必须按年份检索；接口返回评分、排名和在追人数，
     * 和放送表的结构差异较大，因此单独走这一个地址。
     */
    private String archiveApiUrl = "https://api.bgm.tv/v0/search/subjects";

    /**
     * 往季番剧最早覆盖到哪一年。
     *
     * 更早的番数量很少，且和现在的条目结构不一致，列出 1990 年以前只会让筛选面板变长。
     */
    private int archiveMinYear = 1990;

    /**
     * 首次进入往季页时，每个年份抓几页。
     *
     * 接口单页最多返回 20 条；先抓两页（约 40 部）足够首屏，
     * 用户点「显示更多」时再按页追加，避免一次把整年都拉下来。
     */
    private int archiveInitialPages = 2;

    /**
     * 点一次「显示更多」每年新增几页。
     */
    private int archivePageStep = 1;

    /**
     * 往季每个年份最多抓几页。
     *
     * 10 页约 200 部，再多对逐年浏览意义不大，也容易让外部接口承担过多请求。
     */
    private int archiveMaxPagesPerYear = 10;

    /**
     * 往季排序的先验分数。
     *
     * 评分人数很少的作品按这个分数“收缩”，避免 9.0 分 / 20 人评压过 8.0 分 / 5000 人评。
     * 7.0 接近 Bangumi 整体均分，用它作为先验不会明显抬高或压低整年榜单。
     */
    private double archivePriorScore = 7.0;

    /**
     * 往季排序的先验人数，对应贝叶斯公式里的 m。
     *
     * m=300 时，300 人评的作品有一半权重来自自身评分；人数越少越接近先验分。
     */
    private int archivePriorVotes = 300;

    /**
     * 往季番剧缓存有效期（秒），默认一周。
     *
     * 往年数据不会每天变化，缓存久一点可以避免用户反复切换年份时重复请求。
     */
    private long archiveCacheTtlSeconds = 604_800;
}
