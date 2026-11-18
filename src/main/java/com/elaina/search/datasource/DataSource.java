package com.elaina.search.datasource;

import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.dto.search.SearchFilters;

/**
 * 数据源统一接口（适配器模式的目标接口）
 *所有可被搜索的内容提供方（帖子/用户/图片/网页结果…）必须实现本接口，
 * 使搜索门面以统一签名调用，无需感知各业务服务的异构方法。
 *  接口只暴露一个方法（接口最小化）；
 *  新增数据源 = 新建实现类即可被注册器自动发现，禁止修改任何既有类；
 *
 *
 * @param <T> 结果条目类型
 * @author elaina
 */
public interface DataSource<T> {

    /**
     * 执行搜索
     *
     * @param searchText 搜索关键词（调用方已做敏感词脱敏）
     * @param pageNum    页码（从 1 开始）
     * @param pageSize   每页条数（调用方已做上限校验）
     * @return 分页结果；数据源异常时应由门面降级处理，实现类内部不得吞异常
     */
    IPage<T> doSearch(String searchText, long pageNum, long pageSize);

    /**
     * 执行搜索（带用户上下文，A4.1 §9.9）
 * 默认实现忽略上下文并委托三参方法；需要按用户可见性过滤的数据源（脚本源）覆写本方法。
 * 上下文显式传递，便于并发任务间安全流转。
     *
     * @param context 当前用户上下文（匿名/登录/管理员）
     */
    default IPage<T> doSearch(String searchText, long pageNum, long pageSize, SearchContext context) {
        return doSearch(searchText, pageNum, pageSize);
    }

    /**
     * 执行搜索（带用户上下文 + 数据源筛选）
 * 默认实现忽略来源筛选并委托四参方法；仅脚本源按脚本名筛选（源很多时按源收敛结果）。
     *
     * @param sources 选中的来源标识（脚本名）；null/空表示不筛选
     */
    default IPage<T> doSearch(String searchText, long pageNum, long pageSize, SearchContext context,
                              List<String> sources) {
        return doSearch(searchText, pageNum, pageSize, context);
    }

    /**
     * 执行搜索，并携带脚本源统一筛选条件。
     */
    default IPage<T> doSearch(String searchText, long pageNum, long pageSize, SearchContext context,
                              List<String> sources, SearchFilters filters) {
        return doSearch(searchText, pageNum, pageSize, context, sources);
    }

    /**
     * 列出本数据源可选来源（源筛选用）；默认无来源概念，返回空
     */
    default List<SourceOption> listSources(SearchContext context) {
        return List.of();
    }
}
