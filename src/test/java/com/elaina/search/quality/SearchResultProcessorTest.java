package com.elaina.search.quality;
import com.elaina.search.quality.health.DeadLinkChecker;
import com.elaina.search.quality.health.QualityStats;
import com.elaina.search.quality.sanitize.SearchResultSanitizer;

import java.util.List;
import java.util.concurrent.Executors;

import com.elaina.search.cache.AtsumeCacheManager;
import com.elaina.search.config.search.CrawlerProperties;
import com.elaina.search.config.search.QualityProperties;
import com.elaina.search.manager.SearchResultProcessor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 搜索后处理入口测试：清洗统计透出与死链开关
 *
 * @author elaina
 */
class SearchResultProcessorTest {

    @Test
    @DisplayName("清洗统计随结果一起返回")
    void should_return_stats() {
        SearchResultSanitizer<String> sanitizer = new SearchResultSanitizer<>() {
            @Override
            public List<String> getTypes() {
                return List.of("web");
            }

            @Override
            public List<String> sanitize(List<String> items, QualityStats stats) {
                stats.incrementDuplicate();
                stats.addDeadLink(2);
                return List.of(items.get(0));
            }
        };
        SearchResultProcessor processor = new SearchResultProcessor(
                new SearchResultSanitizerRegistry(List.<SearchResultSanitizer<?>>of(sanitizer)));

        SearchResultProcessor.ProcessedResult<String> result =
                processor.processWithStats("web", List.of("a", "b", "c"));
        assertEquals(1, result.items().size());
        assertEquals(1, result.stats().getDuplicateRemoved());
        assertEquals(2, result.stats().getDeadLinkRemoved());
    }

    @Test
    @DisplayName("死链过滤关闭时不发起任何探测")
    void should_skip_when_disabled() {
        QualityProperties properties = new QualityProperties();
        properties.getDeadLink().setEnabled(false);
        DeadLinkChecker checker = new DeadLinkChecker(properties, new CrawlerProperties(),
                Executors.newSingleThreadExecutor(), new AtsumeCacheManager());
        assertEquals(0, checker.findDead(List.of("https://example.com/a")).size());
    }
}
