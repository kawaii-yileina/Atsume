package com.elaina.search.datasource;

import com.baomidou.mybatisplus.core.metadata.IPage;

/**
 * 数据源统一接口（适配器模式的目标接口）
 * <p>所有可被搜索的内容提供方（帖子/用户/图片/网页结果…）必须实现本接口，
 * 使搜索门面以统一签名调用，无需感知各业务服务的异构方法。</p>
 *
 * <p>设计约束（编码要求 §1.2 开闭原则）：</p>
 * <ul>
 *   <li>接口只暴露一个方法（接口最小化）；</li>
 *   <li>新增数据源 = 新建实现类即可被注册器自动发现，禁止修改任何既有类；</li>
 *   <li>禁止在门面/控制器中出现 instanceof 或 switch(type) 分发具体实现。</li>
 * </ul>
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
}
