package com.elaina.search.model.vo.discover;

import java.io.Serializable;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 发现页里的一个番剧条目。
 *
 * 字段只保留卡片展示和筛选需要的内容：总集数可能为 0（接口没给），
 * 标签已按题材、来源、地区分组，前端不再自己猜标签含义。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DiscoverAnimeVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long bangumiId;

    /**
     * 优先中文名，没有时回退原名。
     */
    private String title;

    private String originalTitle;

    private String coverUrl;

    private double score;

    /**
     * 在追人数，用来解释“为什么算热门”。
     */
    private int doing;

    /**
     * 评分人数。日历接口没有这个字段时为 0；往季搜索接口会返回。
     */
    private int rated;

    private String airDate;

    /**
     * 总集数；0 表示接口没有给出，卡片不显示这一项。
     */
    private int totalEpisodes;

    /**
     * 题材标签，例如奇幻、战斗、恋爱。
     */
    private List<String> genres;

    /**
     * 来源标签，例如漫画改、小说改、原创。
     */
    private List<String> sources;

    /**
     * 地区标签，例如日本、中国、美国。
     */
    private List<String> regions;

    private String detailUrl;
}
