package com.elaina.search.quality;
import com.elaina.search.quality.health.QualityStats;
import com.elaina.search.quality.sanitize.SearchResultSanitizer;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 清洗器注册表测试：按类型路由与重复注册拦截
 *
 * @author elaina
 */
class SearchResultSanitizerRegistryTest {

    @Test
    @DisplayName("按类型路由到对应清洗器，未注册类型原样返回")
    void should_route_by_type() {
        SearchResultSanitizer<String> webSanitizer = new SearchResultSanitizer<>() {
            @Override
            public List<String> getTypes() {
                return List.of("web");
            }

            @Override
            public List<String> sanitize(List<String> items, QualityStats stats) {
                stats.incrementDuplicate();
                return List.of("cleaned");
            }
        };
        SearchResultSanitizerRegistry registry =
                new SearchResultSanitizerRegistry(List.<SearchResultSanitizer<?>>of(webSanitizer));
        QualityStats stats = new QualityStats();

        assertEquals(List.of("cleaned"), registry.sanitize("web", List.of("raw"), stats));
        assertEquals(1, stats.getDuplicateRemoved());
        assertEquals(List.of("raw"), registry.sanitize("post", List.of("raw"), stats));
    }

    @Test
    @DisplayName("同一类型重复注册直接启动失败")
    void should_reject_duplicate_type() {
        SearchResultSanitizer<String> first = simpleSanitizer("web");
        SearchResultSanitizer<String> second = simpleSanitizer("web");
        assertThrows(IllegalStateException.class,
                () -> new SearchResultSanitizerRegistry(List.<SearchResultSanitizer<?>>of(first, second)));
    }

    private SearchResultSanitizer<String> simpleSanitizer(String type) {
        return new SearchResultSanitizer<>() {
            @Override
            public List<String> getTypes() {
                return List.of(type);
            }

            @Override
            public List<String> sanitize(List<String> items, QualityStats stats) {
                return items;
            }
        };
    }
}
