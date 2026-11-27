package com.elaina.search.script.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.utils.http.egress.EgressRequest;
import com.elaina.search.utils.http.egress.EgressResponse;
import com.elaina.search.utils.http.egress.EgressTransport;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 沙箱 fetch polyfill 的 POST 行为测试（需要注入出网层，放在 engine 包内）。
 *
 * @author elaina
 */
class GalleryScriptEngineFetchTest {

    @Test
    @DisplayName("沙箱 fetch 支持 POST JSON，并真实走 http.postJson")
    void should_fetch_post_json() {
        AtomicReference<EgressRequest> captured = new AtomicReference<>();
        EgressTransport transport = request -> {
            captured.set(request);
            return new EgressResponse(200, Map.of("content-type", "application/json"),
                    new ByteArrayInputStream("{\"ok\":true}".getBytes(StandardCharsets.UTF_8)));
        };

        ScriptProperties props = new ScriptProperties();
        props.setAllowedHosts(List.of("93.184.216.34"));
        GalleryScriptEngine engine = new GalleryScriptEngine(props,
                null, null, null, null, transport);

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

        EgressRequest request = captured.get();
        assertEquals("POST", request.method());
        assertEquals("application/json", request.headers().get("Content-Type"));
        assertEquals("{\"q\":\"abc\"}",
                new String(request.body(), StandardCharsets.UTF_8));
    }
}
