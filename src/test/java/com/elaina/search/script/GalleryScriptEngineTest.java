package com.elaina.search.script;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.script.engine.GalleryScriptEngine;
import com.elaina.search.script.error.ScriptExecutionException;
import com.elaina.search.script.error.ScriptNoDetailException;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptMeta;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.elaina.search.config.script.ScriptProperties;

import org.graalvm.polyglot.Source;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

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
        properties.setTimeoutMillis(3000);
        properties.setStatementLimit(2_000_000L);
        engine = new GalleryScriptEngine(properties);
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
        Map<String, Object> result = engine.invokeSearch(definition(js), "伊蕾娜", 2, null);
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
        Map<String, Object> result = engine.invokeSearch(definition(js), "x", 1, null);
        assertEquals("chained-x", ((Map<?, ?>) ((List<?>) result.get("items")).get(0)).get("title"));
    }
    @Test
    @DisplayName("正常脚本：search 返回 Promise 时等待完成后转换")
    void should_await_promise_result() throws Exception {
        String js = """
                function search(keyword, page, opts) {
                  return Promise.resolve({ items: [{ title: keyword + '-p' + page, url: 'https://example.com/p' + page }] });
                }
                """;
        Map<String, Object> result = engine.invokeSearch(definition(js), "伊蕾娜", 3, null);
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
                () -> engine.invokeSearch(definition(js), "x", 1, null));
        System.out.println("HOST_LOOKUP_MSG=" + e.getMessage());
        assertTrue(e.getMessage().contains("执行失败") || e.getMessage().contains("运行错误"));
    }

    @Test
    @DisplayName("安全约束：死循环被语句数限制拦截")
    void should_stop_infinite_loop_by_statement_limit() throws Exception {
        properties.setStatementLimit(50_000L);
        String js = """
                function search(keyword, page, opts) {
                  var i = 0;
                  while (true) { i = i + 1; }
                  return { items: [] };
                }
                """;
        ScriptExecutionException e = assertThrows(ScriptExecutionException.class,
                () -> engine.invokeSearch(definition(js), "x", 1, null));
        System.out.println("STATEMENT_LIMIT_MSG=" + e.getMessage());
        assertTrue(e.getMessage().contains("超限") || e.getMessage().contains("运行错误"));
    }

    @Test
    @DisplayName("安全约束：执行超时被 watchdog 强制中断")
    void should_interrupt_on_timeout() throws Exception {
        properties.setTimeoutMillis(400);
        properties.setStatementLimit(Long.MAX_VALUE / 2);
        String js = """
                function search(keyword, page, opts) {
                  var i = 0;
                  while (true) { i = i + 1; }
                  return { items: [] };
                }
                """;
        assertThrows(ScriptExecutionException.class,
                () -> engine.invokeSearch(definition(js), "x", 1, null));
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
                () -> engine.invokeSearch(definition(js), "x", 1, null));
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
                () -> engine.invokeSearch(definition, "x", 1, null));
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
        Map<String, Object> result = engine.invokeSearch(definition(js), "x", 1, opts);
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
        Map<String, Object> result = engine.invokeDetail(definition(js), "https://example.com/a", SearchContext.anonymous());
        assertEquals("T", result.get("title"));
        assertEquals(2, ((List<?>) result.get("items")).size());
    }

    @Test
    @DisplayName("detail：脚本未实现时抛 ScriptNoDetailException（调用方据此回退）")
    void should_throw_when_detail_absent() throws Exception {
        String js = "function search(keyword, page, opts) { return { items: [] }; }";
        assertThrows(ScriptNoDetailException.class,
                () -> engine.invokeDetail(definition(js), "https://example.com/a", SearchContext.anonymous()));
    }
}
