package com.elaina.search.quality;
import com.elaina.search.quality.health.QualityStats;
import com.elaina.search.quality.sanitize.SearchResultSanitizer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

/**
 * 搜索结果清洗器注册表（A4.2）：把 Spring 收集到的全部清洗器按类型建索引
 *
 * 同一类型重复注册直接启动失败，避免清洗规则被静默覆盖。
 *
 * @author elaina
 */
@Component
public class SearchResultSanitizerRegistry {

    private final Map<String, SearchResultSanitizer<?>> sanitizers;

    public SearchResultSanitizerRegistry(List<SearchResultSanitizer<?>> sanitizerList) {
        Map<String, SearchResultSanitizer<?>> index = new HashMap<>();
        for (SearchResultSanitizer<?> sanitizer : sanitizerList) {
            for (String type : sanitizer.getTypes()) {
                if (index.putIfAbsent(type, sanitizer) != null) {
                    throw new IllegalStateException("重复的搜索结果清洗器注册: " + type);
                }
            }
        }
        this.sanitizers = Map.copyOf(index);
    }

    /**
     * 清洗一页结果；该类型没有专用清洗器时原样返回
     */
    @SuppressWarnings("unchecked")
    public <T> List<T> sanitize(String type, List<T> items, QualityStats stats) {
        SearchResultSanitizer<T> sanitizer = (SearchResultSanitizer<T>) sanitizers.get(type);
        if (sanitizer == null) {
            return items;
        }
        return sanitizer.sanitize(items, stats);
    }
}
