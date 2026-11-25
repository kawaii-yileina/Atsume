package com.elaina.search.model.dto.favorite;

import java.io.Serializable;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 修改收藏状态：按“类型 + 内容键”定位，不要求前端先拿到收藏记录 id。
 *
 * @author elaina
 */
@Data
public class FavoriteStatusRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotBlank(message = "内容类型不能为空")
    private String contentType;

    @NotBlank(message = "内容唯一键不能为空")
    private String contentKey;

    /**
     * wish / watching / watched
     */
    @NotBlank(message = "收藏状态不能为空")
    private String status;
}
