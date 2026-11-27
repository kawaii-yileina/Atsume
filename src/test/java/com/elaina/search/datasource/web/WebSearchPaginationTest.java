package com.elaina.search.datasource.web;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.config.search.CrawlerProperties;
import com.elaina.search.script.engine.ScriptCookieStore;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * 网页搜索分页：搜索引擎一次只给一页结果，本地要能按 pageNum 切片，
 * 不能每页都返回同一批数据，也不能一页塞进所有引擎的全部结果。
 *
 * @author elaina
 */
class WebSearchPaginationTest {

    private WebSearchDataSource dataSource(List<WebEngineStrategy> engines) {
        WebEngineRegistry registry = new WebEngineRegistry(engines);
        registry.doInit();
        CrawlerProperties properties = new CrawlerProperties();
        properties.setCacheTtlMinutes(5);
        Executor direct = Runnable::run;
        WebSearchDataSource dataSource = new WebSearchDataSource(registry, properties, direct,
                mock(ScriptCookieStore.class));
        dataSource.initCache();
        return dataSource;
    }

    @Test
    @DisplayName("三个引擎各 30 条：按 20 条分页返回 3 页，第 4 页为空")
    void should_slice_engine_results_by_page() {
        WebSearchDataSource dataSource = dataSource(List.of(
                new FixedEngine("e1", 30), new FixedEngine("e2", 30), new FixedEngine("e3", 30)));

        List<String> urls = new ArrayList<>();
        for (int pageNum = 1; pageNum <= 5; pageNum++) {
            IPage<WebResult> page = dataSource.doSearch("分页", pageNum, 20);
            assertTrue(page.getRecords().size() <= 20, "单页不能超过请求条数");
            page.getRecords().forEach(result -> urls.add(result.url()));
        }

        assertEquals(90, urls.size(), "翻完全部页应拿到所有引擎结果");
        assertEquals(90, new HashSet<>(urls).size(), "分页不能返回重复结果");
        IPage<WebResult> first = dataSource.doSearch("分页", 1, 20);
        assertEquals(90, first.getTotal(), "总数应等于去重后的全部结果");
        IPage<WebResult> sixth = dataSource.doSearch("分页", 6, 20);
        assertTrue(sixth.getRecords().isEmpty());
        assertEquals(90, sixth.getTotal());
    }

    @Test
    @DisplayName("第 2 页内容与第 1 页不重复")
    void should_not_repeat_first_page_on_second_page() {
        WebSearchDataSource dataSource = dataSource(List.of(new FixedEngine("e1", 30)));
        Set<String> first = new HashSet<>();
        dataSource.doSearch("分页", 1, 10).getRecords().forEach(r -> first.add(r.url()));
        Set<String> second = new HashSet<>();
        dataSource.doSearch("分页", 2, 10).getRecords().forEach(r -> second.add(r.url()));

        assertEquals(10, first.size());
        assertEquals(10, second.size());
        assertTrue(first.stream().noneMatch(second::contains));
    }

    /**
     * 固定条数的引擎替身：结果 URL 可预测，方便校验切片边界。
     */
    private static final class FixedEngine implements WebEngineStrategy {

        private final String name;

        private final int count;

        private final AtomicInteger calls = new AtomicInteger();

        private FixedEngine(String name, int count) {
            this.name = name;
            this.count = count;
        }

        @Override
        public String engine() {
            return name;
        }

        @Override
        public List<WebResult> search(String keyword, int limit) {
            calls.incrementAndGet();
            List<WebResult> results = new ArrayList<>();
            for (int i = 0; i < count && i < limit; i++) {
                results.add(new WebResult("t" + i, "s", "https://example.com/" + name + "/" + i, name));
            }
            return results;
        }
    }
}
