package com.elaina.search.model.vo.content;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

import lombok.Builder;
import lombok.Getter;

/**
 * 帖子展示 VO
 *
 * @author elaina
 */
@Getter
@Builder
public class PostVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String title;

    private String content;

    private List<String> tags;

    private Long userId;

    private String userName;

    private String userAvatar;

    private Long thumbCount;

    private Long favourCount;

    private LocalDateTime createTime;
}
