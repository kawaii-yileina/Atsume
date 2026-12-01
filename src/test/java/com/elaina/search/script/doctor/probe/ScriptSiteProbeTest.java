package com.elaina.search.script.doctor.probe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.script.fetch.FetchNetworkException;
import com.elaina.search.script.fetch.FetchResult;
import com.elaina.search.script.fetch.FetchStatusException;
import com.elaina.search.script.fetch.FetchStrategy;
import com.elaina.search.utils.http.HostCircuitBreaker;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 站点侦查工具测试：限流状态要给出停手指令，成功抓取要带不可信标记。
 *
 * @author elaina
 */
class ScriptSiteProbeTest {

    @Test
    @DisplayName("503 提示停止抓取，不再重复错误前缀")
    void should_ask_to_stop_on_503() {
        FetchStrategy fetchStrategy = mock(FetchStrategy.class);
        when(fetchStrategy.fetch(eq("https://example.com"), isNull()))
                .thenThrow(new FetchStatusException(503));
        ScriptSiteProbe probe = new ScriptSiteProbe(fetchStrategy, new ScriptProperties());

        String result = probe.fetchPage("https://example.com");

        assertTrue(result.contains("503"));
        assertTrue(result.contains("停止"));
        assertFalse(result.contains("抓取失败：抓取失败"));
    }

    @Test
    @DisplayName("429 同样返回停手指令")
    void should_ask_to_stop_on_429() {
        FetchStrategy fetchStrategy = mock(FetchStrategy.class);
        when(fetchStrategy.fetch(eq("https://example.com/api"), isNull()))
                .thenThrow(new FetchStatusException(429));
        ScriptSiteProbe probe = new ScriptSiteProbe(fetchStrategy, new ScriptProperties());

        String result = probe.fetchJson("https://example.com/api");

        assertTrue(result.contains("429"));
        assertTrue(result.contains("停止"));
    }

    @Test
    @DisplayName("503 后只暂停同一路径，其他路径仍可抓取")
    void should_block_only_failed_path_after_503() {
        FetchStrategy fetchStrategy = mock(FetchStrategy.class);
        when(fetchStrategy.fetch(eq("https://example.com/page"), isNull()))
                .thenThrow(new FetchStatusException(503));
        when(fetchStrategy.fetch(eq("https://example.com/api"), isNull()))
                .thenReturn(new FetchResult(200, "application/json", "{}",
                        "https://example.com/api"));
        ScriptProperties properties = new ScriptProperties();
        properties.setEgressMaxPerHostPerSecond(100);
        ScriptSiteProbe probe = new ScriptSiteProbe(fetchStrategy, properties);

        probe.fetchPage("https://example.com/page");
        String second = probe.fetchJson("https://example.com/api");

        assertFalse(second.contains("暂停"));
        verify(fetchStrategy, times(2)).fetch(anyString(), isNull());
    }

    @Test
    @DisplayName("根路径 503 升级为域名级熔断，子域一起暂停")
    void should_block_sibling_subdomains_after_root_503() {
        FetchStrategy fetchStrategy = mock(FetchStrategy.class);
        when(fetchStrategy.fetch(anyString(), isNull()))
                .thenThrow(new FetchStatusException(503));
        ScriptProperties properties = new ScriptProperties();
        properties.setEgressMaxPerHostPerSecond(100);
        ScriptSiteProbe probe = new ScriptSiteProbe(fetchStrategy, properties);

        probe.fetchPage("https://www.example.com/");
        String second = probe.fetchJson("https://api.example.com/data");

        assertTrue(second.contains("暂停"));
        verify(fetchStrategy, times(1)).fetch(anyString(), isNull());
    }

    @Test
    @DisplayName("成功抓取页面时保留结构文本和不可信标记")
    void should_wrap_page_content() {
        FetchStrategy fetchStrategy = mock(FetchStrategy.class);
        when(fetchStrategy.fetch(eq("https://example.com/page"), isNull()))
                .thenReturn(new FetchResult(200, "text/html",
                        "<html><body><p>示例内容</p></body></html>",
                        "https://example.com/page"));
        ScriptSiteProbe probe = new ScriptSiteProbe(fetchStrategy, new ScriptProperties());

        String result = probe.fetchPage("https://example.com/page");

        assertTrue(result.contains("示例内容"));
        assertTrue(result.contains("web:https://example.com/page"));
        assertTrue(result.contains("不可信"));
    }

    @Test
    @DisplayName("源站级状态记录为探查失败，404 不算站点故障")
    void should_record_source_level_failures_only() {
        FetchStrategy fetchStrategy = mock(FetchStrategy.class);
        when(fetchStrategy.fetch(eq("https://example.com/a"), isNull()))
                .thenThrow(new FetchStatusException(403));
        when(fetchStrategy.fetch(eq("https://example.com/b"), isNull()))
                .thenThrow(new FetchStatusException(404));
        ScriptProperties properties = new ScriptProperties();
        properties.setEgressMaxPerHostPerSecond(100);
        ProbeObservation observation = new ProbeObservation();
        ScriptSiteProbe probe = new ScriptSiteProbe(fetchStrategy, properties,
                new HostCircuitBreaker(), observation);

        probe.fetchPage("https://example.com/a");
        probe.fetchPage("https://example.com/b");

        assertEquals(1, observation.failureCount());
        assertTrue(observation.sourceBlocked());
        assertTrue(observation.failureSummary().contains("403"));
    }

    @Test
    @DisplayName("有一次成功抓取后不再判定源站整体不可用")
    void should_not_block_when_any_fetch_succeeds() {
        FetchStrategy fetchStrategy = mock(FetchStrategy.class);
        when(fetchStrategy.fetch(eq("https://example.com/a"), isNull()))
                .thenThrow(new FetchStatusException(503));
        when(fetchStrategy.fetch(eq("https://example.com/b"), isNull()))
                .thenReturn(new FetchResult(200, "text/html", "<html>ok</html>",
                        "https://example.com/b"));
        ScriptProperties properties = new ScriptProperties();
        properties.setEgressMaxPerHostPerSecond(100);
        ProbeObservation observation = new ProbeObservation();
        ScriptSiteProbe probe = new ScriptSiteProbe(fetchStrategy, properties,
                new HostCircuitBreaker(), observation);

        probe.fetchPage("https://example.com/a");
        probe.fetchPage("https://example.com/b");

        assertEquals(1, observation.successCount());
        assertFalse(observation.sourceBlocked());
    }

    @Test
    @DisplayName("同一主机连发两次时第二次被限速")
    void should_throttle_same_host() {
        ScriptProperties properties = new ScriptProperties();
        properties.setEgressMaxPerHostPerSecond(0.1);
        FetchStrategy fetchStrategy = mock(FetchStrategy.class);
        when(fetchStrategy.fetch(eq("https://example.com/api"), isNull()))
                .thenReturn(new FetchResult(200, "application/json", "{}", "https://example.com/api"));
        ScriptSiteProbe probe = new ScriptSiteProbe(fetchStrategy, properties);

        probe.fetchJson("https://example.com/api");
        String second = probe.fetchJson("https://example.com/api");

        assertTrue(second.contains("过于频繁"), second);
        assertTrue(second.contains("停止"));
    }

    @Test
    @DisplayName("站点级连接失败计入探查失败，用于源站不可用判定")
    void should_record_host_unreachable_failure() {
        FetchStrategy fetchStrategy = mock(FetchStrategy.class);
        when(fetchStrategy.fetch(eq("https://example.com/a"), isNull()))
                .thenThrow(new FetchNetworkException("网络请求失败",
                        new java.net.ConnectException("Connection refused")));
        ProbeObservation observation = new ProbeObservation();
        ScriptSiteProbe probe = new ScriptSiteProbe(fetchStrategy, new ScriptProperties(),
                new HostCircuitBreaker(), observation);

        String message = probe.fetchPage("https://example.com/a");

        assertTrue(observation.sourceBlocked());
        assertTrue(observation.failureSummary().contains("网络异常"));
        assertTrue(message.contains("站点连接失败"), message);
    }

    @Test
    @DisplayName("连接被重置不算源站不可用，避免一次断连就放弃整个任务")
    void should_not_treat_connection_reset_as_source_blocked() {
        FetchStrategy fetchStrategy = mock(FetchStrategy.class);
        when(fetchStrategy.fetch(eq("https://example.com/a"), isNull()))
                .thenThrow(new FetchNetworkException("网络请求失败",
                        new java.net.SocketException("Connection reset")));
        ProbeObservation observation = new ProbeObservation();
        ScriptSiteProbe probe = new ScriptSiteProbe(fetchStrategy, new ScriptProperties(),
                new HostCircuitBreaker(), observation);

        String message = probe.fetchPage("https://example.com/a");

        assertEquals(0, observation.failureCount());
        assertFalse(observation.sourceBlocked());
        assertTrue(message.contains("Connection reset"), message);
    }

    @Test
    @DisplayName("域名越界等请求错误不算源站故障，避免误判")
    void should_not_count_request_errors_as_network_failure() {
        FetchStrategy fetchStrategy = mock(FetchStrategy.class);
        when(fetchStrategy.fetch(eq("https://example.com/a"), isNull()))
                .thenThrow(new BusinessException(ErrorCode.OPERATION_ERROR, "域名不在白名单"));
        ProbeObservation observation = new ProbeObservation();
        ScriptSiteProbe probe = new ScriptSiteProbe(fetchStrategy, new ScriptProperties(),
                new HostCircuitBreaker(), observation);

        String message = probe.fetchPage("https://example.com/a");

        assertEquals(0, observation.failureCount());
        assertFalse(observation.sourceBlocked());
        assertTrue(message.contains("白名单"), message);
    }
}
