package com.elaina.search.model.dto.search;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 聚合搜索请求
 *
 * @author elaina
 */
@Data
public class SearchRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 搜索关键词（type 为空时聚合全部数据源）
     */
    @Size(max = 100, message = "搜索词最长 100 字")
    private String searchText;

    /**
     * 搜索类型：post/user/picture/web；为空表示全源聚合
     */
    private String type;

    @Max(value = 10000, message = "页码超出限制")
    private long current = 1;

    @Max(value = 20, message = "每页最多 20 条")
    private long pageSize = 20;

    /**
     * 数据源筛选：仅对脚本源生效（脚本名列表，来自 /search/sources）；为空表示不筛选
     */
    private List<String> sources;

    /**
     * 统一筛选维度，脚本源按 meta.filters 选择性使用。
     */
    private SearchFilters filters;
}
