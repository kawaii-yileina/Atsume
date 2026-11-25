package com.elaina.search.script.doctor;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.script.fetch.FetchResult;
import com.elaina.search.script.fetch.FetchStrategy;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.skill.SkillProvider;
import com.elaina.search.script.test.ScriptTestRunner;
import com.elaina.search.script.test.pagination.ScriptPaginationVerifier;
import com.elaina.search.script.test.pagination.PaginationReport;
import com.elaina.search.service.script.ScriptRevisionService;
import com.elaina.search.service.script.ScriptSourceService;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ScriptDoctorToolsTest {

    @Test
    @DisplayName("postJson 用 JSON Content-Type 走 POST 抓取工具")
    void should_post_json_with_content_type() {
        FetchStrategy fetchStrategy = mock(FetchStrategy.class);
        when(fetchStrategy.post(anyString(), anyString(), anyMap()))
                .thenReturn(new FetchResult(200, "application/json",
                        "{\"ok\":true}", "https://example.com/api"));

        ScriptDoctorTools tools = new ScriptDoctorTools(fetchStrategy,
                mock(SkillProvider.class), mock(ScriptRegistry.class),
                mock(ScriptSourceService.class), mock(ScriptRevisionService.class),
                mock(ScriptTestRunner.class), mock(ScriptPaginationVerifier.class));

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
        ScriptDoctorTools tools = new ScriptDoctorTools(fetchStrategy,
                mock(SkillProvider.class), mock(ScriptRegistry.class),
                mock(ScriptSourceService.class), mock(ScriptRevisionService.class),
                mock(ScriptTestRunner.class), mock(ScriptPaginationVerifier.class));

        tools.postJson("https://example.com/api", "  ");
        verify(fetchStrategy).post(eq("https://example.com/api"), eq("{}"), anyMap());

        when(fetchStrategy.post(anyString(), anyString(), anyMap()))
                .thenThrow(new BusinessException(ErrorCode.OPERATION_ERROR, "接口拒绝"));
        String failed = tools.postJson("https://example.com/api", "{}");
        assertTrue(failed.startsWith("抓取失败: 接口拒绝"));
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

        ScriptDoctorTools tools = new ScriptDoctorTools(fetchStrategy,
                mock(SkillProvider.class), mock(ScriptRegistry.class),
                mock(ScriptSourceService.class), mock(ScriptRevisionService.class),
                mock(ScriptTestRunner.class), mock(ScriptPaginationVerifier.class));

        String page = tools.fetchPage("https://example.com/page");
        assertTrue(page.contains("示例内容"));
        assertTrue(page.contains("web:https://example.com/page"));

        String json = tools.fetchJson("https://example.com/api");
        assertTrue(json.contains("{\"ok\":true}"));
        assertTrue(json.contains("api:https://example.com/api"));
    }

    @Test
    @DisplayName("verifyPagination 返回三态、每页条数和 opts.filters.pageSize 契约提示")
    void should_report_pagination_result() {
        ScriptPaginationVerifier verifier = mock(ScriptPaginationVerifier.class);
        when(verifier.verify(any(), anyString(), anyString(), any())).thenReturn(
                PaginationReport.fail("demo",
                        java.util.List.of(new PaginationReport.PageSnapshot(20, 1, 24),
                                new PaginationReport.PageSnapshot(20, 2, 24)),
                        22, 21,
                        java.util.List.of("第 2 页有 22 条与第 1 页重复；应从第 21 条开始"),
                        java.util.List.of("用「demo」找到 24 条，尝试第 2 页")));

        ScriptDoctorTools tools = new ScriptDoctorTools(mock(FetchStrategy.class),
                mock(SkillProvider.class), mock(ScriptRegistry.class),
                mock(ScriptSourceService.class), mock(ScriptRevisionService.class),
                mock(ScriptTestRunner.class), verifier);

        String result = tools.verifyPagination("function search() { return { items: [] }; }", "demo");

        assertTrue(result.contains("结果=FAIL"));
        assertTrue(result.contains("opts.filters.pageSize"));
        assertTrue(result.contains("第 2 页返回 24 条"));
        assertTrue(result.contains("应从第 21 条开始"));
    }
}
