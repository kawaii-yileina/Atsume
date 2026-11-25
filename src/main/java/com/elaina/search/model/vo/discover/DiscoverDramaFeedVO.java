package com.elaina.search.model.vo.discover;

import java.io.Serializable;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 发现页影视视图。
 *
 * 与番剧一致：stale 表示缓存已过期但还能展示，error 表示最近一次刷新失败；
 * 两者同时存在时前端先显示旧数据，再提示原因，避免整块内容消失。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DiscoverDramaFeedVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String updatedAt;

    private boolean stale;

    private String error;

    private List<DiscoverDramaVO> items;
}
