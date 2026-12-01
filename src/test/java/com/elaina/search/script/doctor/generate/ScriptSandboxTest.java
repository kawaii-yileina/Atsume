package com.elaina.search.script.doctor.generate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.elaina.search.config.script.ScriptDevLimits;
import com.elaina.search.config.script.ScriptExecutionLimits;
import com.elaina.search.datasource.web.browser.BrowserPageFetcher;
import com.elaina.search.script.doctor.probe.ScriptSiteProbe;
import com.elaina.search.script.fetch.FetchStatusException;
import com.elaina.search.script.fetch.FetchStrategy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 探查沙箱行为测试：抓取预算与统计按任务会话隔离，新会话重置，任务结束释放。
 *
 * @author elaina
 */
class ScriptSandboxTest {

    private static final long TASK_ID = 7L;

    @Test
    @DisplayName("抓取次数按会话累计，超过上限后拒绝")
    void should_limit_explore_calls() {
        ScriptDevLimits devLimits = ScriptDevLimits.DEFAULT;
        ScriptSandbox sandbox = new ScriptSandbox(mock(FetchStrategy.class), null,
                ScriptExecutionLimits.DEFAULT, devLimits);

        for (int i = 0; i < devLimits.exploreMaxCalls(); i++) {
            assertTrue(sandbox.tryAcquireExplore(TASK_ID));
        }
        assertFalse(sandbox.tryAcquireExplore(TASK_ID));
        assertTrue(sandbox.exploreBudgetMessage().contains("fetchPage"));
    }

    @Test
    @DisplayName("beginSession 重置抓取预算并换用新的探查器")
    void should_reset_budget_and_probe_on_begin_session() {
        ScriptDevLimits devLimits = ScriptDevLimits.DEFAULT;
        ScriptSandbox sandbox = new ScriptSandbox(mock(FetchStrategy.class), null,
                ScriptExecutionLimits.DEFAULT, devLimits);
        for (int i = 0; i < devLimits.exploreMaxCalls(); i++) {
            sandbox.tryAcquireExplore(TASK_ID);
        }
        ScriptSiteProbe before = sandbox.siteProbe(TASK_ID);

        sandbox.beginSession(TASK_ID);

        assertNotSame(before, sandbox.siteProbe(TASK_ID));
        assertTrue(sandbox.tryAcquireExplore(TASK_ID));
    }

    @Test
    @DisplayName("beginSession 重置抓取结果统计，不会把上一次的源站故障带到新会话")
    void should_reset_probe_observation_on_begin_session() {
        FetchStrategy fetchStrategy = mock(FetchStrategy.class);
        when(fetchStrategy.fetch(anyString(), isNull()))
                .thenThrow(new FetchStatusException(503));
        ScriptExecutionLimits execLimits =
                ScriptExecutionLimits.DEFAULT.withEgressMaxPerHostPerSecond(100);
        ScriptSandbox sandbox = new ScriptSandbox(fetchStrategy, null, execLimits,
                ScriptDevLimits.DEFAULT);

        sandbox.siteProbe(TASK_ID).fetchPage("https://example.com/");
        assertTrue(sandbox.probeObservation(TASK_ID).sourceBlocked());

        sandbox.beginSession(TASK_ID);

        assertFalse(sandbox.probeObservation(TASK_ID).sourceBlocked());
        assertEquals(0, sandbox.probeObservation(TASK_ID).failureCount());
    }

    @Test
    @DisplayName("渲染成功计入探查统计，静态页被拒绝不会误判源站不可用")
    void should_count_render_success_as_probe_success() {
        FetchStrategy fetchStrategy = mock(FetchStrategy.class);
        when(fetchStrategy.fetch(anyString(), isNull()))
                .thenThrow(new FetchStatusException(403));
        BrowserPageFetcher fetcher = mock(BrowserPageFetcher.class);
        when(fetcher.available()).thenReturn(true);
        when(fetcher.fetchHtml(anyString())).thenReturn(
                "<html><body><div class=\"gallery\">"
                        + "<img src=\"https://cdn.example.com/1.jpg\">"
                        + "<img src=\"https://cdn.example.com/2.jpg\">"
                        + "</div></body></html>");
        ScriptExecutionLimits execLimits =
                ScriptExecutionLimits.DEFAULT.withEgressMaxPerHostPerSecond(100);
        ScriptSandbox sandbox = new ScriptSandbox(fetchStrategy, fetcher, execLimits,
                ScriptDevLimits.DEFAULT);

        sandbox.siteProbe(TASK_ID).fetchPage("https://example.com/detail");
        assertTrue(sandbox.probeObservation(TASK_ID).sourceBlocked());

        String rendered = sandbox.renderPage(TASK_ID, "https://example.com/detail");

        assertTrue(rendered.contains("浏览器渲染后的页面结构"));
        assertFalse(sandbox.probeObservation(TASK_ID).sourceBlocked());
    }

    @Test
    @DisplayName("主机刚被限流时不再用浏览器渲染同一站点")
    void should_block_render_when_host_is_throttled() {
        FetchStrategy fetchStrategy = mock(FetchStrategy.class);
        when(fetchStrategy.fetch(anyString(), isNull()))
                .thenThrow(new FetchStatusException(503));
        BrowserPageFetcher fetcher = mock(BrowserPageFetcher.class);
        when(fetcher.available()).thenReturn(true);
        ScriptExecutionLimits execLimits =
                ScriptExecutionLimits.DEFAULT.withEgressMaxPerHostPerSecond(100);
        ScriptSandbox sandbox = new ScriptSandbox(fetchStrategy, fetcher, execLimits,
                ScriptDevLimits.DEFAULT);

        sandbox.siteProbe(TASK_ID).fetchPage("https://example.com/");
        String rendered = sandbox.renderPage(TASK_ID, "https://example.com/gallery");

        assertTrue(rendered.contains("已暂停"));
        verify(fetcher, never()).fetchHtml(anyString());
    }

    @Test
    @DisplayName("并发任务各自持有预算与统计，互不影响")
    void should_isolate_sessions_between_tasks() {
        ScriptDevLimits devLimits = ScriptDevLimits.DEFAULT.withExploreMaxCalls(1);
        ScriptSandbox sandbox = new ScriptSandbox(mock(FetchStrategy.class), null,
                ScriptExecutionLimits.DEFAULT, devLimits);

        sandbox.beginSession(1L);
        sandbox.beginSession(2L);

        assertTrue(sandbox.tryAcquireExplore(1L));
        assertFalse(sandbox.tryAcquireExplore(1L));
        // 另一个任务不应被第一个任务的预算影响
        assertTrue(sandbox.tryAcquireExplore(2L));
        assertNotSame(sandbox.siteProbe(1L), sandbox.siteProbe(2L));

        sandbox.endSession(1L);
        sandbox.endSession(2L);
    }
}
