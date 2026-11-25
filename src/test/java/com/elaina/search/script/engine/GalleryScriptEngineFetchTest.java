package com.elaina.search.script.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import com.elaina.search.config.script.ScriptProperties;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 沙箱 fetch polyfill 的 POST 行为测试（需要注入 HttpClient，放在 engine 包内）。
 *
 * @author elaina
 */
class GalleryScriptEngineFetchTest {

    @Test
    @DisplayName("沙箱 fetch 支持 POST JSON，并真实走 http.postJson")
    void should_fetch_post_json() throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        @SuppressWarnings("unchecked")
        HttpResponse<InputStream> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.headers()).thenReturn(HttpHeaders.of(
                Map.of("content-type", List.of("application/json")), (name, value) -> true));
        when(response.body()).thenReturn(new ByteArrayInputStream(
                "{\"ok\":true}".getBytes(StandardCharsets.UTF_8)));
        when(httpClient.send(any(HttpRequest.class),
                org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<InputStream>>any()))
                .thenReturn(response);

        ScriptProperties props = new ScriptProperties();
        props.setAllowedHosts(List.of("93.184.216.34"));
        GalleryScriptEngine engine = new GalleryScriptEngine(props,
                null, null, null, null, httpClient);

        String script = """
                function search(keyword, page, opts) {
                  return fetch('https://93.184.216.34/api', {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ q: keyword })
                  }).then(function (r) { return r.json(); })
                    .then(function (data) {
                      return { items: [{ title: data.ok ? 'posted' : 'no',
                        url: 'https://93.184.216.34/x' }] };
                    });
                }
                """;
        Map<String, Object> result = engine.invokeSearch(
                "fetch-post", script, "abc", 1, null);
        Map<?, ?> item = (Map<?, ?>) ((List<?>) result.get("items")).get(0);
        assertEquals("posted", item.get("title"));

        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient).send(captor.capture(), any());
        assertEquals("POST", captor.getValue().method());
        assertEquals("application/json",
                captor.getValue().headers().firstValue("Content-Type").orElse(""));
    }
}
