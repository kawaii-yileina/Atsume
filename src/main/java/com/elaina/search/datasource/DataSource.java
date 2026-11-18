package com.elaina.search.datasource;

import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.dto.search.SearchFilters;

/**
 * 各数据源统一接口（适配器模式，目标接口）。
 * 所有可变数据源都实现该接口，由实现类自行适配帖子/用户/图片/网页等异构查询。
 * 接口只暴露一个检索入口，参数统一收敛到 {@link SearchQuery}，新增维度不再叠加方法；
 * 新增数据源等于新增实现类，由注册器自动发现，不需要修改任何既有类。
 *
 * @param <T> 数据源结果类型
 * @author elaina
 */
public interface DataSource<T> {

    /**
     * 执行检索。
     *
     * @param query 统一检索参数
     * @return 分页结果，数据源异常时由上层降级，实现类内部不吞异常
     */
    IPage<T> doSearch(SearchQuery query);

    /**
     * 兼容旧调用：仅关键词与分页。
     *
     * 这些按参数展开的重载保留下来，是为了不逼所有调用方一次性改成构造 SearchQuery：
     * 门面、订阅任务等存量代码仍按原签名调用，内部统一转成一个 SearchQuery，
     * 这样实现类只需要实现带 SearchQuery 的那一个方法。
     *
     * @param searchText 关键词
     * @param pageNum    页码
     * @param pageSize   每页条数
     */
    default IPage<T> doSearch(String searchText, long pageNum, long pageSize) {
        return doSearch(SearchQuery.of(searchText, pageNum, pageSize));
    }

    /**
     * 兼容旧调用：带用户上下文。
     *
     * @param searchText 关键词
     * @param pageNum    页码
     * @param pageSize   每页条数
     * @param context    当前用户上下文
     */
    default IPage<T> doSearch(String searchText, long pageNum, long pageSize, SearchContext context) {
        return doSearch(SearchQuery.of(searchText, pageNum, pageSize, context));
    }

    /**
     * 兼容旧调用：带用户上下文与来源筛选。
     *
     * @param searchText 关键词
     * @param pageNum    页码
     * @param pageSize   每页条数
     * @param context    当前用户上下文
     * @param sources    选中的来源标识
     */
    default IPage<T> doSearch(String searchText, long pageNum, long pageSize, SearchContext context,
                              List<String> sources) {
        return doSearch(new SearchQuery(searchText, pageNum, pageSize, context, sources, null));
    }

    /**
     * 兼容旧调用：带用户上下文、来源筛选与统一筛选条件。
     *
     * @param searchText 关键词
     * @param pageNum    页码
     * @param pageSize   每页条数
     * @param context    当前用户上下文
     * @param sources    选中的来源标识
     * @param filters    统一筛选条件
     */
    default IPage<T> doSearch(String searchText, long pageNum, long pageSize, SearchContext context,
                              List<String> sources, SearchFilters filters) {
        return doSearch(new SearchQuery(searchText, pageNum, pageSize, context, sources, filters));
    }

    /**
     * 列出该类数据源下可选来源，默认无来源维度。
     *
     * @param context 当前用户上下文
     */
    default List<SourceOption> listSources(SearchContext context) {
        return List.of();
    }
}
