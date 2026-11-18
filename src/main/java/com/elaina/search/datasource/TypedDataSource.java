package com.elaina.search.datasource;
import com.elaina.search.model.enums.SearchTypeEnum;

/**
 * 带类型标识的数据源细化接口（接口隔离原则）
 * 不强制所有数据源声明类型，只有"需要被分类搜索/注册器发现"的数据源才实现本接口；
 * 类型值必须与 {@link com.elaina.search.model.enums.SearchTypeEnum} 的 value 一致。
 *
 * @param <T> 结果条目类型
 * @author elaina
 */
public interface TypedDataSource<T> extends DataSource<T> {

    /**
     * 数据源类型标识（对应 SearchTypeEnum.value）
     */
    String getType();
}
