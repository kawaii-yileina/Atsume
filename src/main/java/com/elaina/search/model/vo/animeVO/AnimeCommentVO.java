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

    private String userName;

    private String avatarUrl;

    private int rate;

    private String comment;

    private long updatedAt;
}
