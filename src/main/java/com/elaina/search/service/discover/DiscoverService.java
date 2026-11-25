package com.elaina.search.service.discover;

import java.util.List;

import com.elaina.search.model.vo.discover.DiscoverAnimeFeedVO;
import com.elaina.search.model.vo.discover.DiscoverArchiveFeedVO;
import com.elaina.search.model.vo.discover.DiscoverDramaFeedVO;

/**
 * 发现页：番剧放送表、本季热门、往季番剧与影视最近更新。
 *
 * 数据来自公开元数据接口，落到本地缓存后再叠加本机的观看记录和收藏状态。
 * 番剧、往季和影视各自缓存，一边失败不会把另一边一起拖垮。
 *
 * @author elaina
 */
public interface DiscoverService {

    /**
     * 番剧发现页。有缓存就直接返回，过期时仍返回旧数据并标记 stale。
     */
    DiscoverAnimeFeedVO animeFeed();

    /**
     * 手动刷新番剧。失败时保留旧缓存并抛出可读错误。
     */
    DiscoverAnimeFeedVO refreshAnime();

    /**
     * 影视最近更新。只读缓存，首次打开发现页时不会主动拖慢番剧首屏。
     */
    DiscoverDramaFeedVO dramaFeed();

    /**
     * 手动刷新影视最近更新。失败时保留旧缓存并抛出可读错误。
     */
    DiscoverDramaFeedVO refreshDrama();

    /**
     * 往季番剧。years 为空时默认返回上一年；pages 控制每个年份抓几页。
     */
    DiscoverArchiveFeedVO archiveFeed(List<Integer> years, int pages);

    /**
     * 强制重新抓取所选年份。部分年份失败仍返回其它年份，全部失败时抛出可读错误。
     */
    DiscoverArchiveFeedVO refreshArchive(List<Integer> years, int pages);

    /**
     * 后台任务调用：只在缓存缺失或过期时抓取，失败只记日志，不影响前台。
     */
    void refreshIfExpired();
}
