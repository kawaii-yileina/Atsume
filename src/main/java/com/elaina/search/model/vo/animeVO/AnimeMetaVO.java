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

    private String airDate;

    private Integer totalEpisodes;

    private List<AnimeCommentVO> comments;
}
