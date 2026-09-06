package com.elaina.search.model.dto.favorite;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 批量查询收藏状态请求：一次网络 IO 回显整页卡片的收藏状态（替代逐卡片 N+1 请求）
 *
 * @author elaina
 */
@Data
public class FavoriteExistsRequest {

    /**
     * 待查询的内容键对（上限 100，足够覆盖任何一页结果）
     */
    @NotEmpty(message = "查询列表不能为空")
    @Size(max = 100, message = "单次最多查询 100 条")
    @Valid
    private List<Item> items;

    /**
     * 内容键对
     */
    @Data
    public static class Item {

        @NotBlank(message = "内容类型不能为空")
        private String contentType;

        @NotBlank(message = "内容标识不能为空")
        private String contentKey;
    }
}
