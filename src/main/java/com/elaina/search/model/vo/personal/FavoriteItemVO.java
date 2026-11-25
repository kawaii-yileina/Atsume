package com.elaina.search.model.vo.personal;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

import lombok.Builder;
import lombok.Getter;

/**
 * 跨源收藏视图：标签从库里的 JSON 字符串解析成数组，避免前端按字符截断
 *
 * @author elaina
 */
@Getter
@Builder
public class FavoriteItemVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String contentType;

    private String source;

    private String contentKey;

    private String title;

    private String coverUrl;

    private String detailUrl;

    /**
     * 收藏分类：wish / watching / watched
     */
    private String status;

    private List<String> tags;

    private LocalDateTime createTime;
}
