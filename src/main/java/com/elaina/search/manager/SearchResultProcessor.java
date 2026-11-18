package com.elaina.search.manager;
import com.elaina.search.quality.SearchResultSanitizerRegistry;
import com.elaina.search.quality.sanitize.SearchResultSanitizer;

import java.util.List;

import com.elaina.search.quality.health.QualityStats;

import org.springframework.stereotype.Component;

/**
 * 搜索结果后处理入口（A4.2）：给控制器与门面提供统一的清洗调用
 *
 * 控制器只需要拿到干净的一页，不感知具体清洗规则；规则由 SearchResultSanitizer SPI 扩展。
 *
 * @author elaina
 */
@Component
public class SearchResultProcessor {

    private final SearchResultSanitizerRegistry sanitizerRegistry;

    public SearchResultProcessor(SearchResultSanitizerRegistry sanitizerRegistry) {
        this.sanitizerRegistry = sanitizerRegistry;
    }

    /**
     * 清洗一页结果（不关心统计数字）
     */
    public <T> List<T> process(String type, List<T> items) {
        return processWithStats(type, items).items();
    }

    /**
     * 清洗一页结果并返回本次统计
     */
    public <T> ProcessedResult<T> processWithStats(String type, List<T> items) {
        QualityStats stats = new QualityStats();
        List<T> sanitized = sanitizerRegistry.sanitize(type, items == null ? List.of() : items, stats);
        return new ProcessedResult<>(sanitized, stats);
    }

    /**
     * 清洗结果与统计
     *
     * @param items 清洗后的结果
     * @param stats 本次过滤统计
     * @param <T>   条目类型
     */
    public record ProcessedResult<T>(List<T> items, QualityStats stats) {
    }
}
