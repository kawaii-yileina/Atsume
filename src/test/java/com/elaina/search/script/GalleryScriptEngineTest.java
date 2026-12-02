package com.elaina.search.script;

import java.lang.reflect.Constructor;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.elaina.search.cache.AtsumeCacheManager;
import com.elaina.search.config.script.ScriptExecutionLimits;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.script.engine.GalleryScriptEngine;
import com.elaina.search.script.error.ScriptExecutionException;
import com.elaina.search.script.error.ScriptNoDetailException;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.service.script.ScriptCredentialService;

import org.graalvm.polyglot.Source;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 脚本沙箱执行引擎测试：功能行为 + 四类安全约束实证
 *
 * @author elaina
 */
class GalleryScriptEngineTest {

    private ScriptProperties properties;

    private GalleryScriptEngine engine;

    @BeforeEach
    void setUp() {
        properties = new ScriptProperties();
        engine = new GalleryScriptEngine(properties);
    }

    @Test
    @DisplayName("Spring 生产构造器必须注入凭据服务，避免脚本请求丢失已保存的登录态")
    void should_inject_credential_service_in_spring_constructor() {
        Constructor<?> constructor = Arrays.stream(GalleryScriptEngine.class.getConstructors())
                .filter(candidate -> candidate.isAnnotationPresent(Autowired.class))
                .findFirst()
                .orElseThrow(() -> new AssertionError("缺少 @Autowired 构造器"));
        List<Class<?>> parameterTypes = Arrays.asList(constructor.getParameterTypes());
        assertTrue(parameterTypes.contains(ScriptCredentialService.class),
                "生产构造器缺少 ScriptCredentialService");
        assertTrue(parameterTypes.contains(AtsumeCacheManager.class),
                "生产构造器缺少 AtsumeCacheManager");
    }

    @Test
    @DisplayName("沙箱 fetch 拒绝不支持的 method，而不是静默降级为 GET")
    void should_reject_unsupported_fetch_method() {
        String js = """
                function search() {
                  return fetch('https://example.com/x', { method: 'PUT' })
                    .then(function () { return { items: [] }; });
                }
                """;
        ScriptExecutionException error = assertThrows(ScriptExecutionException.class,
                () -> engine.invokeSearch("fetch-method", js, "a", 1, null));
        assertTrue(error.getMessage().contains("只支持 GET/POST"));
    }

    private ScriptDefinition definition(String js) throws Exception {
        return new ScriptDefinition(new ScriptMeta(),
                Source.newBuilder("js", js, "test.js").cached(true).buildLiteral(), "memory:test.js");
    }

    @Test
    @DisplayName("正常脚本：search 返回值转换为 Java Map")
    void should_invoke_search_and_convert_result() throws Exception {
        String js = """
                function search(keyword, page, opts) {
                  return { items: [{ title: keyword + '-' + page, url: 'https://example.com/' + page }] };
                }
                """;
        Map<String, Object> result = engine.invokeSearch(definition(js), "伊蕾娜", 2, null, SearchContext.empty());
        Map<String, Object> item = (Map<String, Object>) ((List<?>) result.get("items")).get(0);
        assertEquals("伊蕾娜-2", item.get("title"));
        assertEquals("https://example.com/2", item.get("url"));
    }

    @Test
    @DisplayName("正常脚本：多层 Promise 链也被等待完成")
    void should_await_chained_promise() throws Exception {
        String js = """
                function search(keyword, page, opts) {
                  return Promise.resolve().then(function () {
                    return Promise.resolve().then(function () {
                      return { items: [{ title: 'chained-' + keyword, url: 'https://example.com/c' }] };
                    });
                  });
                }
                """;
        Map<String, Object> result = engine.invokeSearch(definition(js), "x", 1, null, SearchContext.empty());
        assertEquals("chained-x", ((Map<?, ?>) ((List<?>) result.get("items")).get(0)).get("title"));
    }
    @Test
    @DisplayName("脚本可以通过 browser.videoSrc 读取渲染后的视频地址")
    void should_expose_browser_video_src_to_script() throws Exception {
        com.elaina.search.datasource.web.browser.BrowserPageFetcher fetcher =
                org.mockito.Mockito.mock(com.elaina.search.datasource.web.browser.BrowserPageFetcher.class);
        org.mockito.Mockito.when(fetcher.available()).thenReturn(true);
        org.mockito.Mockito.when(fetcher.fetchHtml(
                        org.mockito.ArgumentMatchers.eq("https://93.184.216.34/play"),
                        org.mockito.ArgumentMatchers.anyList(),
                        org.mockito.ArgumentMatchers.anyList()))
                .thenReturn("<html><body><video src=\"https://93.184.216.34/1.m3u8\"></video></body></html>");
        GalleryScriptEngine browserEngine = new GalleryScriptEngine(properties, fetcher, null, null);
        ScriptMeta meta = new ScriptMeta();
        meta.setName("test");
        meta.setAllowedHosts(List.of("93.184.216.34"));
        ScriptDefinition definition = new ScriptDefinition(meta,
                Source.newBuilder("js", """
                        function detail(url) {
                          return { items: [{ title: 'video', url: browser.videoSrc(url) }] };
                        }
                        """, "browser.js").cached(true).buildLiteral(), "memory:browser.js");

        Map<String, Object> result = browserEngine.invokeDetail(
                definition, "https://93.184.216.34/play", SearchContext.empty());
        assertEquals("https://93.184.216.34/1.m3u8",
                ((Map<?, ?>) ((List<?>) result.get("items")).get(0)).get("url"));
    }

    @Test
    @DisplayName("正常脚本：search 返回 Promise 时等待完成后转换")
    void should_await_promise_result() throws Exception {
        String js = """
                function search(keyword, page, opts) {
                  return Promise.resolve({ items: [{ title: keyword + '-p' + page, url: 'https://example.com/p' + page }] });
                }
                """;
        Map<String, Object> result = engine.invokeSearch(definition(js), "伊蕾娜", 3, null, SearchContext.empty());
        Map<String, Object> item = (Map<String, Object>) ((List<?>) result.get("items")).get(0);
        assertEquals("伊蕾娜-p3", item.get("title"));
    }

    @Test
    @DisplayName("安全约束：脚本无法加载 Java 类（allowHostClassLookup=false）")
    void should_block_host_class_lookup() throws Exception {
        String js = """
                function search(keyword, page, opts) {
                  var runtime = java.lang.Runtime.getRuntime();
                  return { items: [] };
                }
                """;
        ScriptExecutionException e = assertThrows(ScriptExecutionException.class,
                () -> engine.invokeSearch(definition(js), "x", 1, null, SearchContext.empty()));
        System.out.println("HOST_LOOKUP_MSG=" + e.getMessage());
        assertTrue(e.getMessage().contains("执行失败") || e.getMessage().contains("运行错误"));
    }

    @Test
    @DisplayName("安全约束：死循环被语句数限制拦截")
    void should_stop_infinite_loop_by_statement_limit() throws Exception {
        GalleryScriptEngine limited = new GalleryScriptEngine(properties, null, null, null,
                ScriptExecutionLimits.DEFAULT.withStatementLimit(50_000L));
        String js = """
                function search(keyword, page, opts) {
                  var i = 0;
                  while (true) { i = i + 1; }
                  return { items: [] };
                }
                """;
        ScriptExecutionException e = assertThrows(ScriptExecutionException.class,
                () -> limited.invokeSearch(definition(js), "x", 1, null, SearchContext.empty()));
        System.out.println("STATEMENT_LIMIT_MSG=" + e.getMessage());
        assertTrue(e.getMessage().contains("超限") || e.getMessage().contains("运行错误"));
    }

    @Test
    @DisplayName("安全约束：执行超时被 watchdog 强制中断")
    void should_interrupt_on_timeout() throws Exception {
        GalleryScriptEngine timed = new GalleryScriptEngine(properties, null, null, null,
                ScriptExecutionLimits.DEFAULT.withTimeoutMillis(400)
                        .withStatementLimit(Long.MAX_VALUE / 2));
        String js = """
                function search(keyword, page, opts) {
                  var i = 0;
                  while (true) { i = i + 1; }
                  return { items: [] };
                }
                """;
        assertThrows(ScriptExecutionException.class,
                () -> timed.invokeSearch(definition(js), "x", 1, null, SearchContext.empty()));
    }

    @Test
    @DisplayName("安全约束：脚本 HTTP 只能访问白名单域名")
    void should_block_non_whitelisted_http_host() throws Exception {
        String js = """
                function search(keyword, page, opts) {
                  var resp = http.get('https://evil.example.com/data');
                  return { items: [] };
                }
                """;
        ScriptExecutionException e = assertThrows(ScriptExecutionException.class,
                () -> engine.invokeSearch(definition(js), "x", 1, null, SearchContext.empty()));
        assertTrue(e.getMessage().contains("白名单"));
    }

    @Test
    @DisplayName("安全约束：脚本声明的 allowedHosts 可放行，但内网地址被 SSRF 拦截")
    void should_block_declared_internal_host() throws Exception {
        ScriptMeta meta = new ScriptMeta();
        meta.setAllowedHosts(List.of("127.0.0.1"));
        String js = """
                function search(keyword, page, opts) {
                  var resp = http.get('https://127.0.0.1/secret');
                  return { items: [] };
                }
                """;
        ScriptDefinition definition = new ScriptDefinition(meta,
                Source.newBuilder("js", js, "internal.js").cached(true).buildLiteral(), "memory:internal.js");
        ScriptExecutionException e = assertThrows(ScriptExecutionException.class,
                () -> engine.invokeSearch(definition, "x", 1, null, SearchContext.empty()));
        assertTrue(e.getMessage().contains("内网") || e.getMessage().contains("非法"));
    }

    @Test
    @DisplayName("白名单域名 + opts 传参可正常执行")
    void should_allow_whitelisted_http_host_with_opts() throws Exception {
        // opts 以 JSON 桥接为原生 JS 对象；真实网络断言在 A2.2 集成测试
        String js = """
                function search(keyword, page, opts) {
                  return { items: [], echo: opts && opts.tag ? opts.tag : 'none' };
                }
                """;
        Map<String, Object> opts = new HashMap<>();
        opts.put("tag", "elaina");
        Map<String, Object> result = engine.invokeSearch(definition(js), "x", 1, opts, SearchContext.empty());
        assertEquals("elaina", result.get("echo"));
    }

    @Test
    @DisplayName("detail：脚本实现 detail(url) 时可执行并转换结果")
    void should_invoke_detail() throws Exception {
        String js = """
                function search(keyword, page, opts) { return { items: [] }; }
                function detail(url) {
                  return { title: 'T', items: [
                    { type: 'image', url: url + '/1.jpg' },
                    { type: 'video', url: 'https://player.example.com/embed/1' }
                  ] };
                }
                """;
        Map<String, Object> result = engine.invokeDetail(definition(js), "https://example.com/a", SearchContext.empty());
        assertEquals("T", result.get("title"));
        assertEquals(2, ((List<?>) result.get("items")).size());
    }

    @Test
    @DisplayName("detail：脚本未实现时抛 ScriptNoDetailException（调用方据此回退）")
    void should_throw_when_detail_absent() throws Exception {
        String js = "function search(keyword, page, opts) { return { items: [] }; }";
        assertThrows(ScriptNoDetailException.class,
                () -> engine.invokeDetail(definition(js), "https://example.com/a", SearchContext.empty()));
    }

    @Test
    @DisplayName("后台预热会构建引擎和 JS 运行时，预热后脚本仍能正常执行")
    void should_invoke_search_after_warm_up() throws Exception {
        GalleryScriptEngine warmed = new GalleryScriptEngine(properties);
        try {
            warmed.warmUp();
            String js = """
                    function search(keyword, page, opts) {
                      return { items: [{ title: keyword + '-' + page }] };
                    }
                    """;
            Map<String, Object> result = warmed.invokeSearch(definition(js), "预热", 2, null, SearchContext.empty());
            Map<String, Object> item = (Map<String, Object>) ((List<?>) result.get("items")).get(0);
            assertEquals("预热-2", item.get("title"));
        } finally {
            warmed.shutdown();
        }
    }

    @Test
    @DisplayName("从未执行脚本就关闭引擎不会报错（引擎懒初始化尚未发生）")
    void should_shutdown_without_initializing_engine() {
        GalleryScriptEngine lazyEngine = new GalleryScriptEngine(properties);
        // 不调用任何执行入口，直接关闭：不能出现空指针
        lazyEngine.shutdown();
    }
}
