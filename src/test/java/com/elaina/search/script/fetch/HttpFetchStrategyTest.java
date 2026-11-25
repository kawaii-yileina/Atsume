package com.elaina.search.script.fetch;

import java.util.List;
import java.util.Map;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import com.elaina.search.config.search.FetchProperties;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.exception.BusinessException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.elaina.search.common.ErrorCode;

/**
 * HTTP 抓取策略测试：域名管控 + SSRF（均在校验阶段拒绝，不发起真实网络请求）
 *
 * @author elaina
 */
class HttpFetchStrategyTest {

    private HttpFetchStrategy strategy(boolean allowAnyDomain, List<String> hosts) {
        ScriptProperties scriptProperties = new ScriptProperties();
        scriptProperties.setAllowedHosts(hosts);
        FetchProperties fetchProperties = new FetchProperties();
        fetchProperties.setAllowAnyDomain(allowAnyDomain);
        return new HttpFetchStrategy(scriptProperties, fetchProperties);
    }

    @Test
    @DisplayName("supports：仅 http/https")
    void should_support_http_only() {
        HttpFetchStrategy strategy = strategy(false, List.of("example.com"));
        assertTrue(strategy.supports("https://example.com/x"));
        assertFalse(strategy.supports("ftp://example.com/x"));
        assertFalse(strategy.supports(""));
    }

    @Test
    @DisplayName("默认仅白名单域名，非白名单被拒")
    void should_reject_non_allowlisted_host() {
        HttpFetchStrategy strategy = strategy(false, List.of("example.com"));
        BusinessException error = assertThrows(BusinessException.class,
                () -> strategy.fetch("https://evil.com/x", null));
        assertEquals(ErrorCode.FORBIDDEN_ERROR.getCode(), error.getCode());
        assertTrue(error.getMessage().contains("域名不在抓取白名单"));
    }

    @Test
    @DisplayName("POST 同样拦截内网地址（SSRF）")
    void should_block_private_host_for_post() {
        HttpFetchStrategy strategy = strategy(true, List.of());
        BusinessException error = assertThrows(BusinessException.class,
                () -> strategy.post("http://127.0.0.1/x", "{}", null));
        assertEquals(ErrorCode.FORBIDDEN_ERROR.getCode(), error.getCode());
        assertTrue(error.getMessage().contains("目标主机地址非法"));
    }

    @Test
    @DisplayName("白名单拒绝时不会真的发出请求")
    void should_not_send_when_host_rejected() throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        ScriptProperties scriptProperties = new ScriptProperties();
        scriptProperties.setAllowedHosts(List.of("example.com"));
        HttpFetchStrategy strategy = new HttpFetchStrategy(scriptProperties,
                new FetchProperties(), null, httpClient);
        assertThrows(BusinessException.class,
                () -> strategy.fetch("https://evil.com/x", null));
        verify(httpClient, never()).send(any(), any());
    }

    @Test
    @DisplayName("POST 成功时发送 JSON 请求体并保留 2xx 状态")
    void should_send_post_body_and_keep_success_status() throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        @SuppressWarnings("unchecked")
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(201);
        when(response.headers()).thenReturn(HttpHeaders.of(
                Map.of("content-type", List.of("application/json")), (name, value) -> true));
        when(response.body()).thenReturn(
                "{\"ok\":true}".getBytes(StandardCharsets.UTF_8));
        when(httpClient.send(any(HttpRequest.class),
                org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<byte[]>>any()))
                .thenReturn(response);

        ScriptProperties scriptProperties = new ScriptProperties();
        scriptProperties.setAllowedHosts(List.of("93.184.216.34"));
        FetchProperties fetchProperties = new FetchProperties();
        HttpFetchStrategy strategy = new HttpFetchStrategy(scriptProperties,
                fetchProperties, null, httpClient);

        FetchResult result = strategy.post("https://93.184.216.34/api",
                "{\"q\":1}", Map.of("Content-Type", "application/json"));
        assertEquals(201, result.status());
        assertEquals("{\"ok\":true}", result.body());

        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient).send(captor.capture(), any());
        assertEquals("POST", captor.getValue().method());
        assertEquals("application/json", captor.getValue().headers()
                .firstValue("Content-Type").orElse(""));
        assertEquals(7, captor.getValue().bodyPublisher().orElseThrow().contentLength());
    }

    @Test
    @DisplayName("全域开启后仍拦截内网地址（SSRF）")
    void should_block_private_host_even_when_any_domain() {
        HttpFetchStrategy strategy = strategy(true, List.of());
        BusinessException error = assertThrows(BusinessException.class,
                () -> strategy.fetch("http://127.0.0.1/x", null));
        assertEquals(ErrorCode.FORBIDDEN_ERROR.getCode(), error.getCode());
        assertTrue(error.getMessage().contains("目标主机地址非法"));
    }
}
