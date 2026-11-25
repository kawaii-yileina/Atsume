package com.elaina.search.model.vo.discover;

import java.io.Serializable;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 发现页的一条影视最近更新。
 *
 * category 为 movie 或 series，前端据此切换「电影 / 连续剧」；
 * remarks 直接来自资源站的更新进度，可能就是“HD国语”这类清晰度说明，
 * 因此只做展示，不在后端猜“更新到第几集”。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DiscoverDramaVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 资源站条目 id，详情页用它拼详情地址。
     */
    private long vodId;

    private String title;

    private String originalTitle;

    private String coverUrl;

    /**
     * movie / series。
     */
    private String category;

    /**
     * 资源站类型名，例如动作片、国产剧。
     */
    private String typeName;

    /**
     * 更新进度或清晰度说明，例如“更新至第 24 集”“HD国语”。
     */
    private String remarks;

    private String year;

    private String area;

    /**
     * 资源站更新时间，格式为 yyyy-MM-dd HH:mm:ss。
     */
    private String updatedAt;

    private String detailUrl;
}
