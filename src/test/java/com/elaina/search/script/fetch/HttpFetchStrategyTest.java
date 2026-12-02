package com.elaina.search.script.fetch;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.elaina.search.config.search.limits.FetchLimits;
import com.elaina.search.config.search.FetchProperties;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.utils.http.egress.EgressRequest;
import com.elaina.search.utils.http.egress.EgressResponse;
import com.elaina.search.utils.http.egress.EgressTransport;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
    void should_not_send_when_host_rejected() {
        StubTransport transport = new StubTransport();
        ScriptProperties scriptProperties = new ScriptProperties();
        scriptProperties.setAllowedHosts(List.of("example.com"));
        HttpFetchStrategy strategy = new HttpFetchStrategy(scriptProperties,
                new FetchProperties(), null, transport);
        assertThrows(BusinessException.class,
                () -> strategy.fetch("https://evil.com/x", null));
        assertTrue(transport.requests.isEmpty());
    }

    @Test
    @DisplayName("POST 成功时发送 JSON 请求体并保留 2xx 状态")
    void should_send_post_body_and_keep_success_status() {
        StubTransport transport = new StubTransport();
        transport.enqueue(201, "{\"ok\":true}", Map.of("content-type", "application/json"));

        ScriptProperties scriptProperties = new ScriptProperties();
        scriptProperties.setAllowedHosts(List.of("93.184.216.34"));
        FetchProperties fetchProperties = new FetchProperties();
        HttpFetchStrategy strategy = new HttpFetchStrategy(scriptProperties,
                fetchProperties, null, transport);

        FetchResult result = strategy.post("https://93.184.216.34/api",
                "{\"q\":1}", Map.of("Content-Type", "application/json"));
        assertEquals(201, result.status());
        assertEquals("{\"ok\":true}", result.body());

        EgressRequest request = transport.requests.get(0);
        assertEquals("POST", request.method());
        assertEquals("application/json", request.headers().get("Content-Type"));
        assertEquals(7, request.body().length);
    }

    @Test
    @DisplayName("响应超过上限时报错，不返回被截断的内容")
    void should_reject_oversized_response() {
        StubTransport transport = new StubTransport();
        transport.enqueue(200, "0".repeat(FetchLimits.MAX_BODY_SIZE + 1),
                Map.of("content-type", "text/plain"));

        ScriptProperties scriptProperties = new ScriptProperties();
        scriptProperties.setAllowedHosts(List.of("93.184.216.34"));
        FetchProperties fetchProperties = new FetchProperties();
        HttpFetchStrategy strategy = new HttpFetchStrategy(scriptProperties,
                fetchProperties, null, transport);

        BusinessException error = assertThrows(BusinessException.class,
                () -> strategy.fetch("https://93.184.216.34/api", null));
        assertTrue(error.getMessage().contains("响应超过上限"));
    }

    @Test
    @DisplayName("GET 连接被重置时换新连接重试一次")
    void should_retry_get_after_connection_reset() {
        StubTransport transport = new StubTransport();
        transport.enqueueFailure(new java.net.SocketException("Connection reset"));
        transport.enqueue(200, "<html>ok</html>", Map.of("content-type", "text/html"));

        ScriptProperties scriptProperties = new ScriptProperties();
        scriptProperties.setAllowedHosts(List.of("93.184.216.34"));
        HttpFetchStrategy strategy = new HttpFetchStrategy(scriptProperties,
                new FetchProperties(), null, transport);

        FetchResult result = strategy.fetch("https://93.184.216.34/page", null);

        assertEquals(200, result.status());
        assertEquals(2, transport.requests.size());
        assertTrue(transport.requests.stream().allMatch(request -> "GET".equals(request.method())));
    }

    @Test
    @DisplayName("POST 连接被重置时不重试，避免重复提交")
    void should_not_retry_post_after_connection_reset() {
        StubTransport transport = new StubTransport();
        transport.enqueueFailure(new java.net.SocketException("Connection reset"));

        ScriptProperties scriptProperties = new ScriptProperties();
        scriptProperties.setAllowedHosts(List.of("93.184.216.34"));
        HttpFetchStrategy strategy = new HttpFetchStrategy(scriptProperties,
                new FetchProperties(), null, transport);

        FetchNetworkException error = assertThrows(FetchNetworkException.class,
                () -> strategy.post("https://93.184.216.34/api", "{\"q\":1}", null));

        assertTrue(error.getMessage().contains("Connection reset"), error.getMessage());
        assertEquals(1, transport.requests.size());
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

    /**
     * 记录请求并按顺序返回预设响应；不建立任何真实连接。
     */
    private static final class StubTransport implements EgressTransport {

        private final List<EgressRequest> requests = new ArrayList<>();

        private final Deque<EgressResponse> responses = new ArrayDeque<>();

        private final Deque<IOException> failures = new ArrayDeque<>();

        void enqueue(int status, String body, Map<String, String> headers) {
            Map<String, String> normalized = new LinkedHashMap<>();
            headers.forEach((name, value) -> normalized.put(name.toLowerCase(), value));
            responses.addLast(new EgressResponse(status, Map.copyOf(normalized),
                    new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8))));
        }

        void enqueueFailure(IOException failure) {
            failures.addLast(failure);
        }

        @Override
        public EgressResponse send(EgressRequest request) throws IOException {
            requests.add(request);
            IOException failure = failures.pollFirst();
            if (failure != null) {
                throw failure;
            }
            EgressResponse response = responses.pollFirst();
            if (response == null) {
                throw new IllegalStateException("没有预置响应");
            }
            return response;
        }
    }
}
