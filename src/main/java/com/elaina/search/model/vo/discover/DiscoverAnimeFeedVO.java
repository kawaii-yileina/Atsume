package com.elaina.search.model.vo.discover;

import java.io.Serializable;
import java.util.List;

import com.elaina.search.model.vo.work.WatchProgressVO;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 发现页番剧视图。
 *
 * stale 表示数据已过期但还能用；error 只在最近一次刷新失败时出现，
 * 前端据此显示“无法连接，可检查代理”，而不是把旧数据当成新数据。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DiscoverAnimeFeedVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 数据抓取时间；从未成功抓取时为 null。
     */
    private String updatedAt;

    private boolean stale;

    private String error;

    private List<DiscoverDayVO> week;

    private List<DiscoverAnimeVO> hot;

    /**
     * 最近在看的番剧，最多 4 条，直接复用观看进度结构。
     */
    private List<WatchProgressVO> continueWatching;

    /**
     * 收藏为“在看”的番剧内容键，用于在放送表里打标记。
     */
    private List<String> watchingKeys;
}
