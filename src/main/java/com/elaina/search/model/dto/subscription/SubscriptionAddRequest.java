package com.elaina.search.model.dto.subscription;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 新增订阅请求
 *
 * @author elaina
 */
@Data
public class SubscriptionAddRequest {

    /**
     * 数据源类型（album/illustration/picture/web）
     */
    @NotBlank(message = "数据源类型不能为空")
    private String searchType;

    /**
     * 订阅关键词
     */
    @NotBlank(message = "关键词不能为空")
    @Size(max = 60, message = "关键词过长")
    private String keyword;
}
