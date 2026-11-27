package com.elaina.search.model.vo.animeVO;

import java.io.Serializable;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Bangumi 番剧元数据。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AnimeMetaVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long bangumiId;

    private String name;

    private String nameCn;

    private String summary;

    private String coverUrl;

    private double score;

    private int rank;

    private int votes;

    private List<String> tags;

    /**
     * 带人数的标签，按 Bangumi 返回顺序（通常按人数倒序）。
     *
     * tags 为纯文本标签，保留旧字段兼容；详情页优先读带人数的 tagStats。
     */
    private List<AnimeTagVO> tagStats;

    /**
     * 1 到 10 分的评分人数，下标 0 对应 1 分。
     *
     * 固定 10 项，缺失的分数补 0，前端不用再判断长度。
     */
    private List<Integer> ratingCounts;

    private String airDate;

    private Integer totalEpisodes;

    private List<AnimeCommentVO> comments;
}
