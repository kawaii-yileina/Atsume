package com.elaina.search.model.dto.post;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serializable;

/**
 * 帖子点赞/收藏操作请求
 *
 * @author elaina
 */
@Data
public class PostOperateRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotNull(message = "帖子 id 不能为空")
    private Long postId;
}
