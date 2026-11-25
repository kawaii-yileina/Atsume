package com.elaina.search.script.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.script.error.ScriptExecutionException;
import com.elaina.search.utils.text.JsonUtils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ScriptHttpClientTest {

    private static final String HOST = "93.184.216.34";

    @Test
    @DisplayName("postJson 用 POST 发送 JSON，并带上正确 Content-Type")
    void should_send_post_json() throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        ScriptEgressGuard egressGuard = mock(ScriptEgressGuard.class);
        when(egressGuard.tryAcquire(anyString())).thenReturn(true);
        when(egressGuard.getCached(anyString())).thenReturn(null);

        HttpResponse<java.io.InputStream> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.headers()).thenReturn(HttpHeaders.of(
                Map.of("content-type", List.of("application/json")), (name, value) -> true));
        when(response.body()).thenReturn(new ByteArrayInputStream(
                "{\"ok\":true}".getBytes(StandardCharsets.UTF_8)));
        when(httpClient.send(any(HttpRequest.class),
                org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<java.io.InputStream>>any()))
                .thenReturn(response);

        ScriptProperties properties = new ScriptProperties();
        properties.setAllowedHosts(List.of(HOST));
        ScriptHttpClient client = client(properties, egressGuard, httpClient, List.of(HOST));

        String json = client.postJson("https://" + HOST + "/api/search",
                "{\"q\":\"test\"}");
        assertEquals(200, JsonUtils.readTree(json).path("status").asInt());
        assertEquals("{\"ok\":true}", JsonUtils.readTree(json).path("body").asText());

        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient).send(captor.capture(), any());
        HttpRequest request = captor.getValue();
        assertEquals("POST", request.method());
        assertEquals("application/json; charset=UTF-8",
                request.headers().firstValue("Content-Type").orElse(""));
        assertEquals("{\"q\":\"test\"}".getBytes(StandardCharsets.UTF_8).length,
                request.bodyPublisher().orElseThrow().contentLength());

        // POST 有副作用，不能被响应缓存命中或被缓存。
        verify(egressGuard, never()).getCached(anyString());
        verify(egressGuard, never()).cache(anyString(), anyInt(), anyString(), anyMap());
    }

    @Test
    @DisplayName("post 默认按表单发送，调用方可以覆盖 Content-Type")
    void should_default_post_to_form_and_allow_override() throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        ScriptEgressGuard egressGuard = mock(ScriptEgressGuard.class);
        when(egressGuard.tryAcquire(anyString())).thenReturn(true);
        when(egressGuard.getCached(anyString())).thenReturn(null);

        HttpResponse<java.io.InputStream> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.headers()).thenReturn(HttpHeaders.of(
                Map.of("content-type", List.of("text/plain")), (name, value) -> true));
        when(response.body()).thenReturn(new ByteArrayInputStream("ok".getBytes(StandardCharsets.UTF_8)));
        when(httpClient.send(any(HttpRequest.class),
                org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<java.io.InputStream>>any()))
                .thenReturn(response);

        ScriptProperties properties = new ScriptProperties();
        properties.setAllowedHosts(List.of(HOST));
        ScriptHttpClient client = client(properties, egressGuard, httpClient, List.of(HOST));

        client.post("https://" + HOST + "/api", "a=1");
        ArgumentCaptor<HttpRequest> first = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient).send(first.capture(), any());
        assertEquals("application/x-www-form-urlencoded; charset=UTF-8",
                first.getValue().headers().firstValue("Content-Type").orElse(""));

        client.post("https://" + HOST + "/api", "{\"a\":1}",
                Map.of("Content-Type", "application/json"));
        ArgumentCaptor<HttpRequest> second = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient, org.mockito.Mockito.times(2)).send(second.capture(), any());
        assertTrue(second.getAllValues().get(1).headers()
                .firstValue("Content-Type").orElse("").startsWith("application/json"));
    }

    @Test
    @DisplayName("302 重定向后 POST 改成 GET")
    void should_turn_post_into_get_on_302() throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        ScriptEgressGuard egressGuard = mock(ScriptEgressGuard.class);
        when(egressGuard.tryAcquire(anyString())).thenReturn(true);

        HttpResponse<java.io.InputStream> redirect = response(302, "",
                Map.of("location", List.of("https://" + HOST + "/next")));
        HttpResponse<java.io.InputStream> ok = response(200, "{\"ok\":true}",
                Map.of("content-type", List.of("application/json")));
        when(httpClient.send(any(HttpRequest.class),
                org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<java.io.InputStream>>any()))
                .thenReturn(redirect, ok);

        ScriptProperties properties = new ScriptProperties();
        properties.setAllowedHosts(List.of(HOST));
        ScriptHttpClient client = client(properties, egressGuard, httpClient, List.of(HOST));

        client.post("https://" + HOST + "/start", "a=1");

        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient, org.mockito.Mockito.times(2)).send(captor.capture(), any());
        assertEquals("POST", captor.getAllValues().get(0).method());
        assertEquals("GET", captor.getAllValues().get(1).method());
        assertEquals("/next", captor.getAllValues().get(1).uri().getPath());
    }

    @Test
    @DisplayName("307 重定向保留 POST 和请求体")
    void should_keep_post_on_307() throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        ScriptEgressGuard egressGuard = mock(ScriptEgressGuard.class);
        when(egressGuard.tryAcquire(anyString())).thenReturn(true);

        HttpResponse<java.io.InputStream> redirect = response(307, "",
                Map.of("location", List.of("https://" + HOST + "/next")));
        HttpResponse<java.io.InputStream> ok = response(200, "{\"ok\":true}",
                Map.of("content-type", List.of("application/json")));
        when(httpClient.send(any(HttpRequest.class),
                org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<java.io.InputStream>>any()))
                .thenReturn(redirect, ok);

        ScriptProperties properties = new ScriptProperties();
        properties.setAllowedHosts(List.of(HOST));
        ScriptHttpClient client = client(properties, egressGuard, httpClient, List.of(HOST));

        client.post("https://" + HOST + "/start", "a=1");

        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient, org.mockito.Mockito.times(2)).send(captor.capture(), any());
        assertEquals("POST", captor.getAllValues().get(0).method());
        assertEquals("POST", captor.getAllValues().get(1).method());
        assertEquals(3, captor.getAllValues().get(1).bodyPublisher().orElseThrow().contentLength());
    }

    @Test
    @DisplayName("请求体超过上限时不发请求")
    void should_reject_oversized_post_body() {
        ScriptProperties properties = new ScriptProperties();
        properties.setAllowedHosts(List.of(HOST));
        properties.setMaxBodySize(3);
        ScriptHttpClient client = client(properties,
                mock(ScriptEgressGuard.class), mock(HttpClient.class), List.of(HOST));

        ScriptExecutionException error = assertThrows(ScriptExecutionException.class,
                () -> client.post("https://" + HOST + "/x", "abcd"));
        assertTrue(error.getMessage().contains("请求体超过上限"));
    }

    @Test
    @DisplayName("POST 也要经过域名白名单")
    void should_reject_post_outside_allowlist() throws Exception {
        ScriptProperties properties = new ScriptProperties();
        properties.setAllowedHosts(List.of(HOST));
        HttpClient httpClient = mock(HttpClient.class);
        ScriptHttpClient client = client(properties,
                mock(ScriptEgressGuard.class), httpClient, List.of(HOST));

        ScriptExecutionException error = assertThrows(ScriptExecutionException.class,
                () -> client.post("https://8.8.8.8/x", "a=1"));
        assertTrue(error.getMessage().contains("域名不在白名单内"));
        verify(httpClient, never()).send(any(HttpRequest.class), any());
    }

    @Test
    @DisplayName("重定向到白名单外地址时被拦截，且只发一次请求")
    void should_reject_redirect_outside_allowlist() throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        ScriptEgressGuard egressGuard = mock(ScriptEgressGuard.class);
        when(egressGuard.tryAcquire(anyString())).thenReturn(true);

        HttpResponse<java.io.InputStream> redirect = response(302, "",
                Map.of("location", List.of("http://127.0.0.1/private")));
        when(httpClient.send(any(HttpRequest.class),
                org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<java.io.InputStream>>any()))
                .thenReturn(redirect);

        ScriptProperties properties = new ScriptProperties();
        properties.setAllowedHosts(List.of(HOST));
        ScriptHttpClient client = client(properties, egressGuard, httpClient, List.of(HOST));

        ScriptExecutionException error = assertThrows(ScriptExecutionException.class,
                () -> client.post("https://" + HOST + "/start", "a=1"));
        assertTrue(error.getMessage().contains("域名不在白名单内"));
        verify(httpClient, org.mockito.Mockito.times(1)).send(any(), any());
    }

    private ScriptHttpClient client(ScriptProperties properties, ScriptEgressGuard egressGuard,
                                    HttpClient httpClient, List<String> allowedHosts) {
        return new ScriptHttpClient(properties, egressGuard, httpClient, allowedHosts,
                null, null, null, null, null, "", null, null);
    }

    private HttpResponse<java.io.InputStream> response(int status, String body,
                                                       Map<String, List<String>> headers) {
        HttpResponse<java.io.InputStream> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.headers()).thenReturn(HttpHeaders.of(headers, (name, value) -> true));
        when(response.body()).thenReturn(new ByteArrayInputStream(
                body.getBytes(StandardCharsets.UTF_8)));
        return response;
    }
}
