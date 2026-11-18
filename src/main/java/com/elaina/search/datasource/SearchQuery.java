package com.elaina.search.datasource;

import java.util.List;

import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.dto.search.SearchFilters;

/**
 * 统一检索参数，避免接口按参数逐个叠加默认重载。
 *
 * @param searchText 关键词
 * @param pageNum    页码，从 1 开始
 * @param pageSize   每页条数
 * @param context    当前用户上下文，为空时按匿名处理
 * @param sources    选中的来源标识，null 或空表示不过滤
 * @param filters    统一筛选条件，可为 null
 * @author elaina
 */
public record SearchQuery(String searchText, long pageNum, long pageSize,
                          SearchContext context, List<String> sources, SearchFilters filters) {

    /**
     * 收敛空上下文，避免实现类重复判空。
     */
    public SearchQuery {
        context = context == null ? SearchContext.anonymous() : context;
    }

    /**
     * 只带关键词与分页的常用构造。
     */
    public static SearchQuery of(String searchText, long pageNum, long pageSize) {
        return new SearchQuery(searchText, pageNum, pageSize, SearchContext.anonymous(), null, null);
    }

    /**
     * 带用户上下文的常用构造。
     */
    public static SearchQuery of(String searchText, long pageNum, long pageSize, SearchContext context) {
        return new SearchQuery(searchText, pageNum, pageSize, context, null, null);
    }
}
