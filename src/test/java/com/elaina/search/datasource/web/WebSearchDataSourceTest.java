package com.elaina.search.datasource.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.config.search.CrawlerProperties;
import com.elaina.search.datasource.web.engine.WebEngineRequest;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.script.engine.ScriptCookieStore;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 网页数据源行为基线：多引擎合并、缓存命中、单引擎失败降级与会话透传。
 *
 * @author elaina
 */
class WebSearchDataSourceTest {

    private WebSearchDataSource dataSource(List<WebEngineStrategy> engines, ScriptCookieStore cookies) {
        WebEngineRegistry registry = new WebEngineRegistry(engines);
        registry.doInit();
        CrawlerProperties properties = new CrawlerProperties();
        properties.setCacheTtlMinutes(5);
        Executor direct = Runnable::run;
        WebSearchDataSource dataSource = new WebSearchDataSource(registry, properties, direct, cookies);
        dataSource.initCache();
        return dataSource;
    }

    @Test
    @DisplayName("多引擎结果合并，第二次相同查询命中缓存")
    void should_merge_engines_and_cache_results() {
        StubEngine first = new StubEngine("e1", "r1");
        StubEngine second = new StubEngine("e2", "r2");
        WebSearchDataSource dataSource = dataSource(List.of(first, second),
                mock(ScriptCookieStore.class));

        IPage<WebResult> one = dataSource.doSearch("x", 1, 3);
        IPage<WebResult> two = dataSource.doSearch("x", 1, 3);

        assertEquals(2, one.getRecords().size());
        assertEquals(2, two.getRecords().size());
        assertEquals(1, first.calls.get());
        assertEquals(1, second.calls.get());
    }

    @Test
    @DisplayName("单引擎异常时其余引擎结果仍返回")
    void should_degrade_failed_engine() {
        StubEngine broken = new StubEngine("broken", "r");
        broken.fail = true;
        StubEngine healthy = new StubEngine("healthy", "ok");
        WebSearchDataSource dataSource = dataSource(List.of(broken, healthy),
                mock(ScriptCookieStore.class));

        IPage<WebResult> page = dataSource.doSearch("x", 1, 3);

        assertEquals(1, page.getRecords().size());
        assertEquals("ok", page.getRecords().get(0).title());
    }

    @Test
    @DisplayName("查询携带按引擎绑定的 Cookie 与 UA")
    void should_pass_session_to_engine() {
        StubEngine engine = new StubEngine("e1", "r");
        ScriptCookieStore cookies = mock(ScriptCookieStore.class);
        when(cookies.cookieHeader("e1", "www.bing.com")).thenReturn("sid=1");
        when(cookies.cookieHeader("e1", "cdn.example")).thenReturn("");
        when(cookies.userAgent("e1")).thenReturn("UA/1");
        when(cookies.sessionSuffix("e1")).thenReturn(":c1");
        WebSearchDataSource dataSource = dataSource(List.of(engine), cookies);

        dataSource.doSearch("x", 1, 3, SearchContext.empty());

        assertTrue(engine.lastRequest.hasSession());
        assertEquals("sid=1", engine.lastRequest.cookieHeader("www.bing.com"));
        // 跳转到第三方主机时不能带上搜索站点的 Cookie。
        assertEquals("", engine.lastRequest.cookieHeader("cdn.example"));
        assertEquals("UA/1", engine.lastRequest.userAgent());
    }

    /**
     * 可控网页引擎替身。
     */
    private static final class StubEngine implements WebEngineStrategy {

        private final String name;

        private final String title;

        private final AtomicInteger calls = new AtomicInteger();

        private boolean fail;

        private WebEngineRequest lastRequest;

        private StubEngine(String name, String title) {
            this.name = name;
            this.title = title;
        }

        @Override
        public String engine() {
            return name;
        }

        @Override
        public List<WebResult> search(String keyword, int limit) {
            calls.incrementAndGet();
            if (fail) {
                throw new IllegalStateException("boom");
            }
            return List.of(new WebResult(title, "snippet", "https://example.com/" + title, name));
        }

        @Override
        public List<WebResult> search(String keyword, int limit, WebEngineRequest request) {
            lastRequest = request;
            return search(keyword, limit);
        }
    }
}
