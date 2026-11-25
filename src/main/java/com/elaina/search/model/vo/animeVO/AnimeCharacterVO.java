package com.elaina.search.model.vo.animeVO;

import java.io.Serializable;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Bangumi 角色。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AnimeCharacterVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private long id;

    private String name;

    /**
     * 与作品的关系，例如「主角」「配角」「旁白」。
     */
    private String relation;

    private String avatarUrl;

    /**
     * 声优；没有声优时为空串。
     */
    private String actorName;
}
