package com.elaina.search.script.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.elaina.search.config.script.ScriptExecutionLimits;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.script.error.ScriptExecutionException;
import com.elaina.search.utils.http.egress.EgressRequest;
import com.elaina.search.utils.http.egress.EgressResponse;
import com.elaina.search.utils.http.egress.EgressTransport;
import com.elaina.search.utils.text.JsonUtils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ScriptHttpClientTest {

    private static final String HOST = "93.184.216.34";

    @Test
    @DisplayName("postJson 发 POST 带 JSON，并带上正确的 Content-Type")
    void should_send_post_json() {
        StubTransport transport = new StubTransport();
        transport.enqueue(200, "{\"ok\":true}", Map.of("content-type", "application/json"));
        ScriptHttpClient client = client(properties(), egressGuard(), transport, List.of(HOST));

        String json = client.postJson("https://" + HOST + "/api/search",
                "{\"q\":\"test\"}");
        assertEquals(200, JsonUtils.readTree(json).path("status").asInt());
        assertEquals("{\"ok\":true}", JsonUtils.readTree(json).path("body").asText());

        EgressRequest request = transport.requests.get(0);
        assertEquals("POST", request.method());
        assertEquals("application/json; charset=UTF-8",
                request.headers().get("Content-Type"));
        assertEquals("{\"q\":\"test\"}".getBytes(StandardCharsets.UTF_8).length,
                request.body().length);
    }

    @Test
    @DisplayName("post 默认表单类型，并允许方法用请求头覆盖 Content-Type")
    void should_default_post_to_form_and_allow_override() {
        StubTransport transport = new StubTransport();
        transport.enqueue(200, "ok", Map.of("content-type", "text/plain"));
        transport.enqueue(200, "ok", Map.of("content-type", "text/plain"));
        ScriptHttpClient client = client(properties(), egressGuard(), transport, List.of(HOST));

        client.post("https://" + HOST + "/api", "a=1");
        client.post("https://" + HOST + "/api", "{\"a\":1}",
                Map.of("Content-Type", "application/json"));

        assertEquals("application/x-www-form-urlencoded; charset=UTF-8",
                transport.requests.get(0).headers().get("Content-Type"));
        assertEquals("application/json",
                transport.requests.get(1).headers().get("Content-Type"));
    }

    @Test
    @DisplayName("302 重定向后 POST 改成 GET")
    void should_turn_post_into_get_on_302() {
        StubTransport transport = new StubTransport();
        transport.enqueue(302, "", Map.of("location", "https://" + HOST + "/next"));
        transport.enqueue(200, "{\"ok\":true}", Map.of("content-type", "application/json"));
        ScriptHttpClient client = client(properties(), egressGuard(), transport, List.of(HOST));

        client.post("https://" + HOST + "/start", "a=1");

        assertEquals(2, transport.requests.size());
        assertEquals("POST", transport.requests.get(0).method());
        assertEquals("GET", transport.requests.get(1).method());
        assertEquals("/next", transport.requests.get(1).uri().getPath());
        assertEquals(null, transport.requests.get(1).body());
    }

    @Test
    @DisplayName("307 重定向保留 POST 和请求体")
    void should_keep_post_on_307() {
        StubTransport transport = new StubTransport();
        transport.enqueue(307, "", Map.of("location", "https://" + HOST + "/next"));
        transport.enqueue(200, "{\"ok\":true}", Map.of("content-type", "application/json"));
        ScriptHttpClient client = client(properties(), egressGuard(), transport, List.of(HOST));

        client.post("https://" + HOST + "/start", "a=1");

        assertEquals(2, transport.requests.size());
        assertEquals("POST", transport.requests.get(0).method());
        assertEquals("POST", transport.requests.get(1).method());
        assertEquals(3, transport.requests.get(1).body().length);
    }

    @Test
    @DisplayName("响应超过上限时明确报错，不返回半截内容")
    void should_reject_oversized_response() {
        ScriptProperties properties = properties();
        ScriptExecutionLimits limits = ScriptExecutionLimits.DEFAULT.withMaxBodySize(8);
        StubTransport transport = new StubTransport();
        transport.enqueue(200, "{\"ok\":true}", Map.of("content-type", "application/json"));
        ScriptHttpClient client = client(properties, limits, egressGuard(), transport, List.of(HOST));

        ScriptExecutionException error = assertThrows(ScriptExecutionException.class,
                () -> client.get("https://" + HOST + "/api"));
        assertTrue(error.getMessage().contains("响应超过上限"));
    }

    @Test
    @DisplayName("正好读满上限时正常返回")
    void should_accept_response_exactly_at_limit() {
        ScriptProperties properties = properties();
        ScriptExecutionLimits limits = ScriptExecutionLimits.DEFAULT.withMaxBodySize(11);
        StubTransport transport = new StubTransport();
        transport.enqueue(200, "{\"ok\":true}", Map.of("content-type", "application/json"));
        ScriptHttpClient client = client(properties, limits, egressGuard(), transport, List.of(HOST));

        String json = client.get("https://" + HOST + "/api");
        assertEquals("{\"ok\":true}", JsonUtils.readTree(json).path("body").asText());
    }

    @Test
    @DisplayName("请求体超过上限时不发请求")
    void should_reject_oversized_post_body() {
        ScriptProperties properties = properties();
        ScriptExecutionLimits limits = ScriptExecutionLimits.DEFAULT.withMaxBodySize(3);
        StubTransport transport = new StubTransport();
        ScriptHttpClient client = client(properties, limits, egressGuard(), transport, List.of(HOST));

        ScriptExecutionException error = assertThrows(ScriptExecutionException.class,
                () -> client.post("https://" + HOST + "/x", "abcd"));
        assertTrue(error.getMessage().contains("请求体超过上限"));
        assertTrue(transport.requests.isEmpty());
    }

    @Test
    @DisplayName("POST 也要经过域名白名单")
    void should_reject_post_outside_allowlist() {
        StubTransport transport = new StubTransport();
        ScriptHttpClient client = client(properties(), egressGuard(), transport, List.of(HOST));

        ScriptExecutionException error = assertThrows(ScriptExecutionException.class,
                () -> client.post("https://8.8.8.8/x", "a=1"));
        assertTrue(error.getMessage().contains("域名不在白名单内"));
        assertTrue(transport.requests.isEmpty());
    }

    @Test
    @DisplayName("重定向到白名单外地址时被拦截，且只发一次请求")
    void should_reject_redirect_outside_allowlist() {
        StubTransport transport = new StubTransport();
        transport.enqueue(302, "", Map.of("location", "http://127.0.0.1/private"));
        ScriptHttpClient client = client(properties(), egressGuard(), transport, List.of(HOST));

        ScriptExecutionException error = assertThrows(ScriptExecutionException.class,
                () -> client.post("https://" + HOST + "/start", "a=1"));
        assertTrue(error.getMessage().contains("域名不在白名单内"));
        assertEquals(1, transport.requests.size());
    }

    @Test
    @DisplayName("凭据按主机隔离：A 站的 Cookie 不会发给 B 站")
    void should_not_leak_credential_to_other_allowed_host() {
        String otherHost = "8.8.8.8";
        StubTransport transport = new StubTransport();
        transport.enqueue(200, "{}", Map.of("content-type", "application/json"));
        transport.enqueue(200, "{}", Map.of("content-type", "application/json"));
        ScriptProperties properties = properties();
        properties.setAllowedHosts(List.of(HOST, otherHost));
        ScriptHttpClient client = new ScriptHttpClient(properties, egressGuard(), transport,
                List.of(HOST, otherHost), null, null, null, null, null,
                Map.of(HOST, "sid=secret"), null, null, ScriptExecutionLimits.DEFAULT);

        client.get("https://" + HOST + "/api");
        client.get("https://" + otherHost + "/api");

        assertEquals("sid=secret", transport.requests.get(0).headers().get("Cookie"));
        assertEquals(null, transport.requests.get(1).headers().get("Cookie"));
    }

    private ScriptProperties properties() {
        ScriptProperties properties = new ScriptProperties();
        properties.setAllowedHosts(List.of(HOST));
        return properties;
    }

    private ScriptEgressGuard egressGuard() {
        ScriptEgressGuard egressGuard = mock(ScriptEgressGuard.class);
        when(egressGuard.tryAcquire(anyString())).thenReturn(true);
        when(egressGuard.getCached(anyString())).thenReturn(null);
        return egressGuard;
    }

    private ScriptHttpClient client(ScriptProperties properties, ScriptEgressGuard egressGuard,
                                    EgressTransport transport, List<String> allowedHosts) {
        return client(properties, ScriptExecutionLimits.DEFAULT, egressGuard, transport, allowedHosts);
    }

    private ScriptHttpClient client(ScriptProperties properties, ScriptExecutionLimits limits,
                                    ScriptEgressGuard egressGuard, EgressTransport transport,
                                    List<String> allowedHosts) {
        return new ScriptHttpClient(properties, egressGuard, transport, allowedHosts,
                null, null, null, null, null, Map.of(), null, null, limits);
    }

    /**
     * 记录请求并按顺序返回预设响应；不建立任何真实连接。
     */
    private static final class StubTransport implements EgressTransport {

        private final List<EgressRequest> requests = new ArrayList<>();

        private final Deque<EgressResponse> responses = new ArrayDeque<>();

        void enqueue(int status, String body, Map<String, String> headers) {
            Map<String, String> normalized = new LinkedHashMap<>();
            headers.forEach((name, value) -> normalized.put(name.toLowerCase(), value));
            responses.addLast(new EgressResponse(status, Map.copyOf(normalized),
                    new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8))));
        }

        @Override
        public EgressResponse send(EgressRequest request) {
            requests.add(request);
            EgressResponse response = responses.pollFirst();
            if (response == null) {
                throw new IllegalStateException("没有预置响应");
            }
            return response;
        }
    }
}
