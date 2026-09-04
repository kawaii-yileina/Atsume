package com.elaina.search.model.dto.post;

import com.elaina.search.common.PageRequest;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serializable;
import java.util.List;

/**
 * 帖子查询请求（MySQL 管理端查询与 ES 检索共用条件载体）
 *
 * @author elaina
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class PostQueryRequest extends PageRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String title;

    private String content;

    /**
     * 全文检索关键词（ES 使用）
     */
    private String searchText;

    private List<String> tags;

    private Long userId;

    private Integer notRead;

    /**
     * 仅本人
     */
    private Boolean my;
}
