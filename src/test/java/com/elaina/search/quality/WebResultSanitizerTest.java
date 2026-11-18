package com.elaina.search.quality;
import com.elaina.search.quality.health.DeadLinkChecker;
import com.elaina.search.quality.health.QualityStats;
import com.elaina.search.quality.sanitize.WebResultSanitizer;

import java.util.List;
import java.util.Set;

import com.elaina.search.datasource.web.WebResult;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 网页结果清洗测试：跨引擎去重、无效地址与死链过滤
 *
 * @author elaina
 */
class WebResultSanitizerTest {

    @Test
    @DisplayName("同一页面不同引擎/追踪参数只保留一条，死链与非法地址被移除")
    void should_dedupe_and_filter() {
        DeadLinkChecker checker = mock(DeadLinkChecker.class);
        when(checker.findDead(any())).thenReturn(Set.of("https://example.com/dead"));
        WebResultSanitizer sanitizer = new WebResultSanitizer(checker);

        List<WebResult> items = List.of(
                new WebResult("页面 A", "摘要", "https://example.com/a?utm_source=bing", "bing"),
                new WebResult("页面 A", "摘要", "https://www.example.com/a/", "baidu"),
                new WebResult("死链", "摘要", "https://example.com/dead", "sogou"),
                new WebResult("非法", "摘要", "javascript:void(0)", "bing"));

        QualityStats stats = new QualityStats();
        List<WebResult> result = sanitizer.sanitize(items, stats);

        assertEquals(1, result.size());
        assertEquals("bing", result.get(0).source());
        assertEquals(1, stats.getDuplicateRemoved());
        assertEquals(2, stats.getDeadLinkRemoved());
    }

    @Test
    @DisplayName("空列表直接返回，不触发死链探测")
    void should_skip_empty() {
        DeadLinkChecker checker = mock(DeadLinkChecker.class);
        WebResultSanitizer sanitizer = new WebResultSanitizer(checker);
        assertEquals(0, sanitizer.sanitize(List.of(), new QualityStats()).size());
    }
}
