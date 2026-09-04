package com.elaina.search.model.dto.post;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 帖子写请求（新增/修改共用）
 *
 * @author elaina
 */
@Data
public class PostUpdateRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    @NotBlank(message = "标题不能为空")
    @Size(max = 80, message = "标题最长 80 字")
    private String title;

    @NotBlank(message = "内容不能为空")
    @Size(max = 8192, message = "内容最长 8192 字")
    private String content;

    @Size(max = 5, message = "标签最多 5 个")
    private List<String> tags;
}
