package com.elaina.search.model.dto.favorite;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 收藏新增请求（跨源统一模型）
 *
 * @author elaina
 */
@Data
public class FavoriteAddRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotBlank(message = "内容类型不能为空")
    private String contentType;

    @NotBlank(message = "来源不能为空")
    private String source;

    @NotBlank(message = "内容唯一键不能为空")
    @Size(max = 512, message = "内容唯一键过长")
    private String contentKey;

    @NotBlank(message = "标题不能为空")
    @Size(max = 256, message = "标题最长 256 字")
    private String title;

    private String coverUrl;

    private String detailUrl;

    /**
     * 收藏状态：wish / watching / watched；为空按“想看”处理。
     */
    private String status;

    /**
     * 统一标签（前端传原始 tag，服务端归一脱敏）
     */
    private List<String> tags;
}
