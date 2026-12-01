package com.elaina.search.script.doctor.probe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.script.doctor.generate.ScriptSandbox;
import com.elaina.search.script.fetch.FetchResult;
import com.elaina.search.script.fetch.FetchStrategy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 探查抓取工具测试：任务 id 由实例显式绑定，抓取预算只在绑定任务上扣减。
 *
 * @author elaina
 */
class ScriptProbeFetchToolsTest {

    private static final long TASK_ID = 42L;

    @Test
    @DisplayName("postJson 用 JSON Content-Type 走 POST 抓取工具")
    void should_post_json_with_content_type() {
        FetchStrategy fetchStrategy = mock(FetchStrategy.class);
        when(fetchStrategy.post(anyString(), anyString(), anyMap()))
                .thenReturn(new FetchResult(200, "application/json",
                        "{\"ok\":true}", "https://example.com/api"));

        ScriptProbeFetchTools tools = toolsWith(fetchStrategy);

        String result = tools.postJson("https://example.com/api", "{\"q\":\"test\"}");
        assertTrue(result.contains("{\"ok\":true}"));
        assertTrue(result.contains("api-post:https://example.com/api"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<java.util.Map<String, String>> headers =
                ArgumentCaptor.forClass(java.util.Map.class);
        verify(fetchStrategy).post(eq("https://example.com/api"), eq("{\"q\":\"test\"}"),
                headers.capture());
        assertTrue(headers.getValue().get("Content-Type").startsWith("application/json"));
    }

    @Test
    @DisplayName("postJson 空请求体补 {}，失败时返回可读原因")
    void should_default_empty_body_and_wrap_error() {
        FetchStrategy fetchStrategy = mock(FetchStrategy.class);
        when(fetchStrategy.post(anyString(), anyString(), anyMap()))
                .thenReturn(new FetchResult(200, "application/json", "{}", "https://example.com/api"));
        ScriptProbeFetchTools tools = toolsWith(fetchStrategy);

        tools.postJson("https://example.com/api", "  ");
        verify(fetchStrategy).post(eq("https://example.com/api"), eq("{}"), anyMap());

        when(fetchStrategy.post(anyString(), anyString(), anyMap()))
                .thenThrow(new BusinessException(ErrorCode.OPERATION_ERROR, "接口拒绝"));
        String failed = tools.postJson("https://example.com/api", "{}");
        assertTrue(failed.startsWith("抓取失败：接口拒绝"));
    }

    @Test
    @DisplayName("fetchPage 包装网页文本，fetchJson 返回接口原文")
    void should_fetch_page_and_json() {
        FetchStrategy fetchStrategy = mock(FetchStrategy.class);
        when(fetchStrategy.fetch(eq("https://example.com/page"), isNull()))
                .thenReturn(new FetchResult(200, "text/html",
                        "<html><body><p>示例内容</p></body></html>",
                        "https://example.com/page"));
        when(fetchStrategy.fetch(eq("https://example.com/api"), isNull()))
                .thenReturn(new FetchResult(200, "application/json",
                        "{\"ok\":true}", "https://example.com/api"));

        ScriptProbeFetchTools tools = toolsWith(fetchStrategy);

        String page = tools.fetchPage("https://example.com/page");
        assertTrue(page.contains("示例内容"));
        assertTrue(page.contains("web:https://example.com/page"));

        String json = tools.fetchJson("https://example.com/api");
        assertTrue(json.contains("{\"ok\":true}"));
        assertTrue(json.contains("api:https://example.com/api"));
    }

    @Test
    @DisplayName("抓取预算只在实例绑定的任务上扣减")
    void should_charge_bound_task_only() {
        ScriptSandbox sandbox = mock(ScriptSandbox.class);
        ScriptSiteProbe probe = mock(ScriptSiteProbe.class);
        when(sandbox.tryAcquireExplore(TASK_ID)).thenReturn(true);
        when(sandbox.siteProbe(TASK_ID)).thenReturn(probe);
        when(probe.fetchPage("https://example.com/page")).thenReturn("页面内容");
        ScriptProbeFetchTools tools = new ScriptProbeFetchTools(sandbox, TASK_ID);

        String result = tools.fetchPage("https://example.com/page");

        assertEquals("页面内容", result);
        verify(sandbox).tryAcquireExplore(TASK_ID);
        verify(sandbox, never()).tryAcquireExplore(0L);
        verify(sandbox).siteProbe(TASK_ID);
    }

    @Test
    @DisplayName("没有有效任务 id 时拒绝创建抓取工具")
    void should_reject_missing_task_id() {
        assertThrows(IllegalArgumentException.class,
                () -> new ScriptProbeFetchTools(mock(ScriptSandbox.class), 0L));
    }

    private ScriptProbeFetchTools toolsWith(FetchStrategy fetchStrategy) {
        ScriptProperties properties = new ScriptProperties();
        ScriptSandbox sandbox = new ScriptSandbox(fetchStrategy, properties, null);
        sandbox.beginSession(TASK_ID);
        return new ScriptProbeFetchTools(sandbox, TASK_ID);
    }
}
