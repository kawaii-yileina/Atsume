package com.elaina.search.datasource.web.browser;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import com.elaina.search.config.search.CrawlerProperties;
import com.elaina.search.utils.text.JsonUtils;
import com.fasterxml.jackson.databind.JsonNode;

import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

/**
 * 通过 CDP 驱动 Xvfb 中的非 headless Chrome，渲染页面并返回 DOM。
 *
 * @author elaina
 */
@Slf4j
public final class CdpPageFetcher {

    private static final String STEALTH_SCRIPT = """
            (() => {
              try { Object.defineProperty(Navigator.prototype, 'webdriver',
                { get: () => undefined, configurable: true }); } catch (e) {}
              try { Object.defineProperty(navigator, 'languages',
                { get: () => ['zh-CN', 'zh'], configurable: true }); } catch (e) {}
              try { window.chrome = window.chrome || { runtime: {} }; } catch (e) {}
            })();
            """;

    /**
     * 滚动后等待懒加载请求发出并更新 DOM 的时间
     */
    private static final long LAZY_LOAD_WAIT_MILLIS = 600L;

    private CdpPageFetcher() {
    }

    public static Document fetch(String chromePath, String url, String proxy, boolean direct,
                                 Path profile,
                                 CrawlerProperties.Browser browser, long timeoutMillis) {
        Process process = null;
        WebSocket socket = null;
        try {
            int port = freePort();
            List<String> command = new ArrayList<>();
            command.add(chromePath);
            if (browser.getHeadlessFlag() != null && !browser.getHeadlessFlag().isBlank()) {
                command.add(browser.getHeadlessFlag());
            }
            command.add("--remote-debugging-port=" + port);
            command.add("--disable-gpu");
            command.add("--disable-dev-shm-usage");
            command.add("--disable-blink-features=AutomationControlled");
            command.add("--disable-features=AutomationControlled,IsolateOrigins,site-per-process");
            command.add("--exclude-switches=enable-automation");
            command.add("--disable-infobars");
            command.add("--mute-audio");
            command.add("--window-size=1365,900");
            command.add("--no-first-run");
            command.add("--no-default-browser-check");
            command.add("--user-data-dir=" + profile);
            command.add("--lang=" + browser.getLanguage());
            if (direct) {
                command.add("--no-proxy-server");
            } else {
                if (proxy != null && !proxy.isBlank()) {
                    command.add("--proxy-server=" + proxy);
                }
                if (browser.getProxyBypassList() != null && !browser.getProxyBypassList().isBlank()) {
                    command.add("--proxy-bypass-list=" + browser.getProxyBypassList());
                }
            }
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectError(ProcessBuilder.Redirect.DISCARD);
            process = builder.start();
            String endpoint = "http://127.0.0.1:" + port;
            waitForDebugger(endpoint, timeoutMillis);
            Cdp cdp = new Cdp();
            socket = connect(endpoint, timeoutMillis, cdp);
            cdp.attach(socket);
            cdp.send("Page.enable", Map.of());
            cdp.send("Runtime.enable", Map.of());
            cdp.send("Network.enable", Map.of());
            enableRequestInterception(cdp);
            cdp.send("Page.addScriptToEvaluateOnNewDocument", Map.of("source", STEALTH_SCRIPT));
            cdp.send("Page.navigate", Map.of("url", url));
            waitReady(cdp, timeoutMillis);
            triggerLazyLoading(cdp);
            String finalUrl = finalLocation(cdp);
            if (!BrowserUrlGuard.isSafeFinalUrl(finalUrl)) {
                // 页面可能被 302 或前端跳转带到本机/内网地址；
                // 即使请求已经发出，也不能把内网页面内容交给脚本。
                log.warn("cdp browser blocked non-public final location, host={}",
                        BrowserUrlGuard.safeHost(finalUrl));
                return null;
            }
            Object html = cdp.evaluate("document.documentElement.outerHTML");
            if (html == null || String.valueOf(html).isBlank()) {
                return null;
            }
            Document document = Jsoup.parse(String.valueOf(html), finalUrl);
            log.info("cdp page fetched, host={}, title={}, size={}", safeHost(url),
                    document.title(), String.valueOf(html).length());
            return document;
        } catch (Exception e) {
            log.warn("cdp browser fetch failed, host={}, reason={}", safeHost(url),
                    e.getClass().getSimpleName());
            return null;
        } finally {
            if (socket != null) {
                try {
                    socket.sendClose(WebSocket.NORMAL_CLOSURE, "close");
                } catch (RuntimeException ignored) {
                    log.debug("close cdp websocket failed");
                }
            }
            if (process != null) {
                ProcessHandle handle = process.toHandle();
                handle.descendants().forEach(ProcessHandle::destroyForcibly);
                handle.destroyForcibly();
            }
        }
    }

    /**
     * 开启 CDP Fetch 域的请求拦截。必须在导航之前调用，否则首批子资源不会被暂停。
     */
    private static void enableRequestInterception(Cdp cdp) {
        cdp.send("Fetch.enable", Map.of("patterns", List.of(
                Map.of("urlPattern", "http://*", "requestStage", "Request"),
                Map.of("urlPattern", "https://*", "requestStage", "Request"))));
    }

    /**
     * 读取页面最终地址；读取失败返回空串，按“不安全”处理（fail-closed）。
     */
    private static String finalLocation(Cdp cdp) {
        try {
            Object value = cdp.evaluate("location.href");
            return value == null ? "" : String.valueOf(value);
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    public static Document fetchRemote(String endpoint, String url, long timeoutMillis) {
        WebSocket socket = null;
        try {
            String baseUrl = endpoint.replaceAll("/+$", "");
            waitForDebugger(baseUrl, timeoutMillis);
            Cdp cdp = new Cdp();
            socket = connect(baseUrl, timeoutMillis, cdp);
            cdp.attach(socket);
            cdp.send("Page.enable", Map.of());
            cdp.send("Runtime.enable", Map.of());
            cdp.send("Network.enable", Map.of());
            enableRequestInterception(cdp);
            cdp.send("Page.addScriptToEvaluateOnNewDocument", Map.of("source", STEALTH_SCRIPT));
            cdp.send("Page.navigate", Map.of("url", url));
            waitReady(cdp, timeoutMillis);
            triggerLazyLoading(cdp);
            String finalUrl = finalLocation(cdp);
            if (!BrowserUrlGuard.isSafeFinalUrl(finalUrl)) {
                log.warn("remote cdp browser blocked non-public final location, host={}",
                        BrowserUrlGuard.safeHost(finalUrl));
                return null;
            }
            Object html = cdp.evaluate("document.documentElement.outerHTML");
            if (html == null || String.valueOf(html).isBlank()) {
                return null;
            }
            Document document = Jsoup.parse(String.valueOf(html), finalUrl);
            log.info("remote cdp page fetched, host={}, title={}, size={}",
                    safeHost(url), document.title(), String.valueOf(html).length());
            return document;
        } catch (Exception e) {
            log.warn("remote cdp browser fetch failed, host={}, reason={}", safeHost(url),
                    e.getClass().getSimpleName());
            return null;
        } finally {
            if (socket != null) {
                try {
                    socket.sendClose(WebSocket.NORMAL_CLOSURE, "close");
                } catch (RuntimeException ignored) {
                    log.debug("close remote cdp websocket failed");
                }
            }
        }
    }

    /**
     * 滚动到页面底部再回到顶部，触发懒加载图片。
     *
     * 很多站点的图片在进入视口前只有 data-src，渲染后不滚动就看不到真实地址；
     * 这里只做通用滚动，不点击任何按钮，避免对站点产生副作用。
     */
    private static void triggerLazyLoading(Cdp cdp) {
        try {
            cdp.evaluate("(function(){"
                    + "var step=Math.max(window.innerHeight,600);"
                    + "for(var y=0;y<document.body.scrollHeight;y+=step){window.scrollTo(0,y);}"
                    + "window.scrollTo(0,document.body.scrollHeight);"
                    + "window.scrollTo(0,0);return 1;})()");
            Thread.sleep(LAZY_LOAD_WAIT_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException ignored) {
            // 滚动失败不影响页面本身，继续用当前 DOM 抓取
        }
    }

    private static void waitForDebugger(String baseUrl, long timeoutMillis) throws Exception {
        URI endpoint = URI.create(baseUrl + "/json/version");
        HttpClient client = HttpClient.newHttpClient();
        long deadline = System.currentTimeMillis() + Math.max(2000L, timeoutMillis);
        while (System.currentTimeMillis() < deadline) {
            try {
                HttpResponse<String> response = client.send(
                        HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(2)).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200) {
                    return;
                }
            } catch (IOException ignored) {
                log.debug("cdp devtools not ready");
            }
            Thread.sleep(100);
        }
        throw new IllegalStateException("Chrome DevTools port not ready");
    }

    private static WebSocket connect(String baseUrl, long timeoutMillis, Cdp cdp) throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        String listUrl = baseUrl + "/json/list";
        HttpResponse<String> list = client.send(HttpRequest.newBuilder(URI.create(listUrl))
                .GET().build(), HttpResponse.BodyHandlers.ofString());
        JsonNode targets = JsonUtils.readTree(list.body());
        String wsUrl = null;
        for (JsonNode target : targets) {
            if ("page".equals(target.path("type").asText())) {
                wsUrl = target.path("webSocketDebuggerUrl").asText();
                break;
            }
        }
        if (wsUrl == null || wsUrl.isBlank()) {
            String target = URLEncoder.encode("about:blank", StandardCharsets.UTF_8);
            HttpResponse<String> created = client.send(HttpRequest.newBuilder(
                            URI.create(baseUrl + "/json/new?" + target))
                    .PUT(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            wsUrl = JsonUtils.readTree(created.body()).path("webSocketDebuggerUrl").asText();
        }
        wsUrl = rewriteWsUrl(baseUrl, wsUrl);
        return client.newWebSocketBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(2000L, timeoutMillis)))
                .buildAsync(URI.create(wsUrl), cdp)
                .get(Math.max(3, timeoutMillis / 1000), TimeUnit.SECONDS);
    }

    private static String rewriteWsUrl(String baseUrl, String wsUrl) {
        if (wsUrl == null || wsUrl.isBlank()) {
            return wsUrl;
        }
        URI base = URI.create(baseUrl);
        URI socket = URI.create(wsUrl);
        String host = base.getHost();
        int port = base.getPort() > 0 ? base.getPort() : 80;
        String path = socket.getRawPath() == null ? "" : socket.getRawPath();
        String query = socket.getRawQuery() == null ? "" : "?" + socket.getRawQuery();
        return "ws://" + host + ":" + port + path + query;
    }

    private static void waitReady(Cdp cdp, long timeoutMillis) throws Exception {
        long deadline = System.currentTimeMillis() + Math.max(2000L, timeoutMillis);
        while (System.currentTimeMillis() < deadline) {
            Object state = cdp.evaluate("document.readyState");
            if ("complete".equals(String.valueOf(state))) {
                Thread.sleep(800);
                return;
            }
            Thread.sleep(200);
        }
    }

    private static String safeHost(String url) {
        try {
            String host = URI.create(url).getHost();
            return host == null ? "unknown" : host;
        } catch (RuntimeException e) {
            return "invalid";
        }
    }

    private static final class Cdp implements WebSocket.Listener {

        private volatile WebSocket socket;

        private final AtomicLong ids = new AtomicLong();

        private final Map<Long, CompletableFuture<Map<String, Object>>> pending = new ConcurrentHashMap<>();

        private final StringBuilder buffer = new StringBuilder();

        private void attach(WebSocket socket) {
            this.socket = socket;
        }

        Map<String, Object> send(String method, Map<String, Object> params) {
            long id = ids.incrementAndGet();
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("id", id);
            payload.put("method", method);
            payload.put("params", params);
            CompletableFuture<Map<String, Object>> future = new CompletableFuture<>();
            pending.put(id, future);
            try {
                socket.sendText(JsonUtils.toJson(payload), true).get(10, TimeUnit.SECONDS);
                return future.get(20, TimeUnit.SECONDS);
            } catch (Exception e) {
                pending.remove(id);
                throw new IllegalStateException("CDP command failed: " + method, e);
            }
        }

        Object evaluate(String expression) {
            Map<String, Object> result = send("Runtime.evaluate", Map.of(
                    "expression", expression, "returnByValue", true, "awaitPromise", true));
            Object value = result.get("result");
            return value instanceof Map<?, ?> map ? map.get("value") : null;
        }

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public CompletableFuture<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            buffer.append(data);
            if (last) {
                String message = buffer.toString();
                buffer.setLength(0);
                handle(message);
            }
            webSocket.request(1);
            return null;
        }

        private void handle(String text) {
            try {
                Map<String, Object> message = JsonUtils.toMap(text, String.class, Object.class);
                Object idValue = message.get("id");
                if (idValue instanceof Number number) {
                    CompletableFuture<Map<String, Object>> future = pending.remove(number.longValue());
                    if (future != null) {
                        if (message.get("error") != null) {
                            future.completeExceptionally(
                                    new IllegalStateException(String.valueOf(message.get("error"))));
                        } else {
                            Object result = message.get("result");
                            @SuppressWarnings("unchecked")
                            Map<String, Object> resultMap = result instanceof Map<?, ?> map
                                    ? (Map<String, Object>) map : Map.of();
                            future.complete(resultMap);
                        }
                    }
                    return;
                }
                if ("Fetch.requestPaused".equals(message.get("method"))) {
                    handlePausedRequest(message);
                }
            } catch (RuntimeException e) {
                log.debug("parse cdp message failed, reason={}", e.getMessage());
            }
        }

        /**
         * 逐个请求放行或拒绝。事件回调运行在 WebSocket 读线程上，所以只用
         * fire-and-forget 发送命令：如果在这里等待响应，响应也会排到同一个读线程上，造成死锁。
         */
        private void handlePausedRequest(Map<String, Object> message) {
            Object paramsValue = message.get("params");
            if (!(paramsValue instanceof Map<?, ?> params)) {
                return;
            }
            Object requestId = params.get("requestId");
            if (requestId == null) {
                return;
            }
            Object requestValue = params.get("request");
            String url = requestValue instanceof Map<?, ?> request
                    && request.get("url") != null ? String.valueOf(request.get("url")) : "";
            if (BrowserRequestPolicy.isAllowedRequest(url)) {
                String requestIdText = String.valueOf(requestId);
                // 放行失败时把请求显式失败掉：否则它会一直停在 Fetch 拦截里，页面等不到超时。
                sendAsync("Fetch.continueRequest", Map.of("requestId", requestIdText),
                        () -> failRequest(requestIdText));
            } else {
                log.debug("cdp blocked non-public request, host={}",
                        BrowserUrlGuard.safeHost(url));
                failRequest(String.valueOf(requestId));
            }
        }

        private void failRequest(String requestId) {
            sendAsync("Fetch.failRequest", Map.of(
                    "requestId", requestId,
                    "errorReason", "BlockedByClient"), null);
        }

        /**
         * 只把命令写进 WebSocket，不等待 CDP 响应；响应带回来的 id 没有注册 pending，
         * 会被当作未知消息忽略。
         *
         * 事件回调运行在 WebSocket 读线程上，不能阻塞等待响应：如果在这里 get()，
         * 响应会排到同一个读线程后面，造成死锁。失败时执行 onFailure 做兜底。
         */
        private void sendAsync(String method, Map<String, Object> params, Runnable onFailure) {
            long id = ids.incrementAndGet();
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("id", id);
            payload.put("method", method);
            payload.put("params", params);
            CompletableFuture<WebSocket> sent;
            try {
                sent = socket.sendText(JsonUtils.toJson(payload), true);
            } catch (RuntimeException e) {
                log.warn("cdp async command failed, method={}, reason={}", method,
                        e.getClass().getSimpleName());
                if (onFailure != null) {
                    onFailure.run();
                }
                return;
            }
            sent.whenComplete((ignored, error) -> {
                if (error != null) {
                    log.warn("cdp async command failed, method={}, reason={}", method,
                            error.getClass().getSimpleName());
                    if (onFailure != null) {
                        onFailure.run();
                    }
                }
            });
        }
    }
}
