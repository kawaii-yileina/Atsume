package com.elaina.search.model.dto.search;

import java.io.Serializable;
import java.util.List;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import lombok.Data;

/**
 * 网页 AI 重排请求。
 *
 * @author elaina
 */
@Data
public class WebRerankRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotBlank(message = "重排查询词不能为空")
    @Size(max = 100, message = "重排查询词最长 100 个字符")
    private String searchText;

    @Min(value = 1, message = "页码从 1 开始")
    private long current = 1;

    /**
     * META 只使用标题和摘要，CONTENT 会抓取正文。
     */
    private String level = "META";

    private List<String> sources;

    private SearchFilters filters;
}
