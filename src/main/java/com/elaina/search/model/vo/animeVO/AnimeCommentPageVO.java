package com.elaina.search.model.vo.animeVO;

import java.io.Serializable;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Bangumi 吐槽分页。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AnimeCommentPageVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 该条目的吐槽总数，用于页签标题和判断是否还有下一页。
     */
    private long total;

    private int offset;

    private int limit;

    private boolean hasMore;

    private List<AnimeCommentVO> items;
}
