package com.elaina.search.model.vo.animeVO;

import java.io.Serializable;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Bangumi 短评。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AnimeCommentVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Bangumi 吐槽编号，用于翻页去重和列表 key。
     */
    private long id;

    private String userName;

    private String avatarUrl;

    private int rate;

    private String comment;

    private long updatedAt;
}
