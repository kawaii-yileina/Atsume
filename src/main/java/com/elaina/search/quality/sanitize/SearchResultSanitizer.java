package com.elaina.search.quality.sanitize;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.quality.health.QualityStats;

import java.util.List;

/**
 * 搜索结果清洗器 SPI（A4.2）：按搜索类型对一页结果做去重与失效过滤
 *
 * 新增清洗规则 = 新增实现类并交给 Spring 注册，门面与控制器零修改；
 * 实现类声明的类型必须与 SearchTypeEnum.value 一致。
 *
 * @param <T> 条目类型
 * @author elaina
 */
public interface SearchResultSanitizer<T> {

    /**
     * 处理的搜索类型（可覆盖多个类型，如插画与图集共用同一套清洗逻辑）
     */
    List<String> getTypes();

    /**
     * 清洗一页结果
     *
     * @param items 原始结果（调用方私有集合）
     * @param stats 质量统计（累计去重/死链数量）
     * @return 清洗后的结果
     */
    List<T> sanitize(List<T> items, QualityStats stats);
}
