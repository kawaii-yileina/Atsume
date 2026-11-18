package com.elaina.search.datasource.web.captcha;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.datasource.web.browser.BrowserPageFetcher;
import com.elaina.search.datasource.web.browser.BrowserProxyPool;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.vo.captcha.CaptchaSessionVO;
import com.elaina.search.script.engine.ScriptCookieStore;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.utils.http.SsrfUtils;
import com.elaina.search.utils.text.JsonUtils;
import com.fasterxml.jackson.databind.JsonNode;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 人工验证会话，复用无头 Chrome 和 CDP 截取验证码页面，验证成功后保存 Cookie。
 *
 * @author elaina
 */
@Service
@Slf4j
public class CaptchaSessionService {

    private static final long SESSION_TTL_MILLIS = 5 * 60_000L;

    private static final Map<String, Set<String>> ENGINE_HOSTS = Map.of(
            "google", Set.of("www.google.com", "google.com", "www.google.com.hk", "consent.google.com"),
            "bing", Set.of("cn.bing.com", "www.bing.com"),
            "baidu", Set.of("www.baidu.com"),
            "sogou", Set.of("www.sogou.com"));

    private final BrowserPageFetcher browserPageFetcher;

    private final BrowserProxyPool proxyPool;

    private final ScriptCookieStore cookieStore;

    private final ScriptRegistry scriptRegistry;

    private final Map<String, Session> sessions = new ConcurrentHashMap<>();

    public CaptchaSessionService(BrowserPageFetcher browserPageFetcher, BrowserProxyPool proxyPool,
                                 ScriptCookieStore cookieStore) {
        this(browserPageFetcher, proxyPool, cookieStore, null);
    }

    @Autowired
    public CaptchaSessionService(BrowserPageFetcher browserPageFetcher, BrowserProxyPool proxyPool,
                                 ScriptCookieStore cookieStore, ScriptRegistry scriptRegistry) {
        this.browserPageFetcher = browserPageFetcher;
        this.proxyPool = proxyPool;
        this.cookieStore = cookieStore;
        this.scriptRegistry = scriptRegistry;
    }

    public CaptchaSessionVO start(String source, String url, Long userId) {
        ThrowUtils.throwIf(userId == null, ErrorCode.NOT_LOGIN_ERROR, "登录后可使用人工验证");
        ThrowUtils.throwIf(!browserPageFetcher.available(), ErrorCode.OPERATION_ERROR,
                "浏览器验证未启用，请先安装 Chrome 或 Edge");
        String safeSource = source == null || source.isBlank() ? "script" : source.trim();
        validateSource(safeSource, userId);
        validateSourceHost(safeSource, url, userId);
        validateUrl(url);
        cleanupExpired();
        ThrowUtils.throwIf(!browserPageFetcher.tryAcquireBrowserSlot(), ErrorCode.OPERATION_ERROR,
                "服务器内存不足或浏览器并发已满，请稍后重试");
        String id = UUID.randomUUID().toString();
        Session session = new Session(id, safeSource, url, userId,
                Instant.now().plusMillis(SESSION_TTL_MILLIS), browserPageFetcher);
        try {
            session.start(browserPageFetcher, proxyPool);
            session.holdBrowserSlot = true;
            sessions.put(id, session);
            return new CaptchaSessionVO(id, session.source, url, session.screenshot(), "PENDING",
                    "验证页面已加载，请完成验证");
        } catch (RuntimeException e) {
            if (session.holdBrowserSlot) {
                session.close();
            } else {
                browserPageFetcher.releaseBrowserSlot();
            }
            log.error("start captcha session failed, source={}, reason={}", source, e.getMessage(), e);
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "验证码会话创建失败");
        }
    }

    public CaptchaSessionVO click(String id, double xRatio, double yRatio, Long userId) {
        Session session = requireSession(id, userId);
        try {
            session.click(xRatio, yRatio);
            return session.view("已点击验证页面，请继续完成验证");
        } catch (Exception e) {
            log.warn("click captcha failed, id={}, reason={}", id, e.getMessage());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "验证页面点击失败");
        }
    }

    public CaptchaSessionVO type(String id, String text, Long userId) {
        Session session = requireSession(id, userId);
        try {
            session.type(text == null ? "" : text);
            return session.view("已输入验证内容，请继续完成验证");
        } catch (Exception e) {
            log.warn("type captcha failed, id={}, reason={}", id, e.getMessage());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "验证页面输入失败");
        }
    }

    public CaptchaSessionVO submit(String id, String code, Long userId) {
        Session session = requireSession(id, userId);
        try {
            session.submit(code == null ? "" : code.trim());
            boolean gone = session.waitChallengeGone(8_000);
            String screenshot = session.screenshot();
            if (!gone) {
                return new CaptchaSessionVO(id, session.source, session.url, screenshot,
                        "PENDING", "验证码尚未通过，请重新输入");
            }
            String cookies = session.cookies();
            String userAgent = session.userAgent();
            if (cookies == null || cookies.isBlank()) {
                log.warn("captcha passed but no cookie captured, source={}, userId={}",
                        session.source, session.userId);
                return new CaptchaSessionVO(id, session.source, session.url, screenshot,
                        "PENDING", "验证已通过，但未获取会话 Cookie，请重试");
            }
            cookieStore.save(session.source, session.userId, cookies, userAgent);
            log.info("captcha verified, source={}, userId={}", session.source, session.userId);
            return new CaptchaSessionVO(id, session.source, session.url, screenshot,
                    "VERIFIED", "验证通过，正在重新搜索");
        } catch (Exception e) {
            log.warn("submit captcha failed, id={}, reason={}", id, e.getMessage());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "验证码提交失败");
        }
    }

    public CaptchaSessionVO status(String id, Long userId) {
        Session session = requireSession(id, userId);
        return new CaptchaSessionVO(id, session.source, session.url, session.screenshot(),
                "PENDING", "等待验证");
    }

    public void cancel(String id, Long userId) {
        Session session = requireSession(id, userId);
        sessions.remove(id);
        session.close();
    }

    private Session requireSession(String id, Long userId) {
        cleanupExpired();
        Session session = sessions.get(id);
        ThrowUtils.throwIf(session == null || session.expiresAt.isBefore(Instant.now()),
                ErrorCode.PARAMS_ERROR, "验证会话不存在或已过期");
        ThrowUtils.throwIf(!Objects.equals(session.userId, userId), ErrorCode.NO_AUTH_ERROR,
                "无权访问该验证会话");
        return session;
    }

    private void cleanupExpired() {
        Instant now = Instant.now();
        sessions.entrySet().removeIf(entry -> {
            if (entry.getValue().expiresAt.isBefore(now)) {
                entry.getValue().close();
                return true;
            }
            return false;
        });
    }

    private void validateSource(String source, Long userId) {
        if (scriptRegistry == null) {
            return;
        }
        boolean engineSource = ENGINE_HOSTS.containsKey(source);
        boolean scriptSource = scriptRegistry.getAccessibleDefinitions(SearchContext.of(userId))
                .stream().anyMatch(definition -> source.equals(definition.meta().getName()));
        ThrowUtils.throwIf(!engineSource && !scriptSource, ErrorCode.PARAMS_ERROR,
                "验证来源不受支持");
    }

    private void validateSourceHost(String source, String url, Long userId) {
        if (scriptRegistry == null) {
            return;
        }
        String host;
        try {
            host = URI.create(url).getHost();
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "验证地址不合法");
        }
        if (host == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "验证地址不合法");
        }
        String normalizedHost = host.toLowerCase(Locale.ROOT);
        Set<String> engineHosts = ENGINE_HOSTS.get(source);
        if (engineHosts != null) {
            ThrowUtils.throwIf(engineHosts.stream().noneMatch(item -> item.equalsIgnoreCase(normalizedHost)),
                    ErrorCode.PARAMS_ERROR, "验证地址与来源不匹配");
            return;
        }
        for (ScriptDefinition definition : scriptRegistry.getAccessibleDefinitions(SearchContext.of(userId))) {
            if (!source.equals(definition.meta().getName())) {
                continue;
            }
            List<String> allowedHosts = definition.meta().getAllowedHosts();
            ThrowUtils.throwIf(allowedHosts == null || allowedHosts.stream()
                            .noneMatch(item -> item != null && item.equalsIgnoreCase(normalizedHost)),
                    ErrorCode.PARAMS_ERROR, "验证地址与脚本来源不匹配");
            return;
        }
        throw new BusinessException(ErrorCode.PARAMS_ERROR, "验证来源不受支持");
    }

    private void validateUrl(String url) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "验证地址非法");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost();
        if (!("http".equals(scheme) || "https".equals(scheme)) || host == null
                || !SsrfUtils.isPublicAddress(host)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "验证地址不安全");
        }
    }

    @PreDestroy
    public void shutdown() {
        sessions.values().forEach(Session::close);
        sessions.clear();
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static final class Session {

        private final String id;

        private final String source;

        private final String url;

        private final Long userId;

        private final Instant expiresAt;

        private final HttpClient httpClient = HttpClient.newHttpClient();

        private final AtomicLong commandIds = new AtomicLong();

        private final Map<Long, CompletableFuture<Map<String, Object>>> pending = new ConcurrentHashMap<>();

        private final BrowserPageFetcher browserPageFetcher;

        private Process process;

        private java.net.http.WebSocket webSocket;

        private boolean holdBrowserSlot;

        private Session(String id, String source, String url, Long userId, Instant expiresAt,
                        BrowserPageFetcher browserPageFetcher) {
            this.id = id;
            this.source = source;
            this.url = url;
            this.userId = userId;
            this.expiresAt = expiresAt;
            this.browserPageFetcher = browserPageFetcher;
        }

        private void start(BrowserPageFetcher browser, BrowserProxyPool proxyPool) {
            Path profile = browser.profileRoot().resolve("captcha")
                    .resolve(userId == null ? "anon" : String.valueOf(userId))
                    .resolve(safeName(source));
            try {
                Files.createDirectories(profile);
                int port = freePort();
                List<String> command = new ArrayList<>();
                command.add(browser.chromePath());
                if (browser.browserOptions().getHeadlessFlag() != null
                        && !browser.browserOptions().getHeadlessFlag().isBlank()) {
                    command.add(browser.browserOptions().getHeadlessFlag());
                }
                command.add("--remote-debugging-port=" + port);
                command.add("--remote-allow-origins=*");
                command.add("--disable-gpu");
                command.add("--no-sandbox");
                command.add("--disable-dev-shm-usage");
                command.add("--disable-blink-features=AutomationControlled");
                command.add("--no-first-run");
                command.add("--no-default-browser-check");
                command.add("--window-size=1280,1000");
                command.add("--lang=" + browser.browserOptions().getLanguage());
                command.add("--user-data-dir=" + profile);
                String proxy = proxyPool.next();
                if (proxy == null || proxy.isBlank()) {
                    proxy = browser.browserOptions().getProxyServer();
                }
                if (proxy == null || proxy.isBlank()) {
                    proxy = firstNonBlank(System.getenv("HTTPS_PROXY"), System.getenv("HTTP_PROXY"),
                            System.getenv("https_proxy"), System.getenv("http_proxy"));
                }
                if (proxy != null && !proxy.isBlank()) {
                    command.add("--proxy-server=" + proxy);
                }
                ProcessBuilder builder = new ProcessBuilder(command);
                builder.redirectError(ProcessBuilder.Redirect.DISCARD);
                process = builder.start();
                waitForDebugger(port);
                String wsUrl = createTarget(port);
                webSocket = httpClient.newWebSocketBuilder()
                        .buildAsync(URI.create(wsUrl), new CdpListener())
                        .get(15, TimeUnit.SECONDS);
                send("Page.enable", Map.of());
                send("Runtime.enable", Map.of());
                send("Network.enable", Map.of());
                send("Emulation.setDeviceMetricsOverride", Map.of(
                        "width", 1280, "height", 1000, "deviceScaleFactor", 1, "mobile", false));
                send("Page.navigate", Map.of("url", url));
                waitReady();
            } catch (Exception e) {
                close();
                throw new BusinessException(ErrorCode.OPERATION_ERROR, "浏览器验证会话启动失败");
            }
        }

        private int freePort() throws IOException {
            try (ServerSocket socket = new ServerSocket(0)) {
                return socket.getLocalPort();
            }
        }

        private void waitForDebugger(int port) throws Exception {
            URI endpoint = URI.create("http://127.0.0.1:" + port + "/json/version");
            for (int i = 0; i < 100; i++) {
                try {
                    HttpResponse<String> response = httpClient.send(
                            HttpRequest.newBuilder(endpoint).GET().build(),
                            HttpResponse.BodyHandlers.ofString());
                    if (response.statusCode() == 200) {
                        return;
                    }
                } catch (IOException ignored) {
                    log.debug("chrome devtools not ready");
                }
                Thread.sleep(100);
            }
            throw new IllegalStateException("Chrome DevTools port not ready");
        }

        private String createTarget(int port) throws Exception {
            HttpResponse<String> list = httpClient.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/json/list"))
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            JsonNode targets = JsonUtils.readTree(list.body());
            for (JsonNode target : targets) {
                if ("page".equals(target.path("type").asText())) {
                    return target.path("webSocketDebuggerUrl").asText();
                }
            }
            String target = URLEncoder.encode(url, StandardCharsets.UTF_8);
            HttpRequest request = HttpRequest.newBuilder(
                            URI.create("http://127.0.0.1:" + port + "/json/new?" + target))
                    .PUT(HttpRequest.BodyPublishers.noBody()).build();
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString());
            Map<String, Object> json = JsonUtils.toMap(response.body(), String.class, Object.class);
            return String.valueOf(json.get("webSocketDebuggerUrl"));
        }

        private void waitReady() throws Exception {
            for (int i = 0; i < 40; i++) {
                Object state = evaluate("document.readyState");
                if ("complete".equals(String.valueOf(state))) {
                    return;
                }
                Thread.sleep(250);
            }
        }

        private void submit(String code) {
            String codeJson = JsonUtils.toJson(code);
            String expression = """
                    (function(){
                      function q(x){try{return document.evaluate(x,document,null,
                        XPathResult.FIRST_ORDERED_NODE_TYPE,null).singleNodeValue;}catch(e){return null;}}
                      var input=q('//input[contains(@name,"captcha") or contains(@id,"captcha") or contains(@placeholder,"验证码")]')
                        || q('//input[@type="text"]');
                      if(input){
                        input.focus();
                        var setter=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;
                        setter.call(input,%s);
                        input.dispatchEvent(new Event('input',{bubbles:true}));
                        input.dispatchEvent(new Event('change',{bubbles:true}));
                      }
                      var btn=q('//button[contains(.,"验证") or contains(.,"提交") or contains(.,"确认")]')
                        || q('//input[@type="submit"]') || q('//button');
                      if(btn){btn.click();}
                      return !!input && !!btn;
                    })()
                    """.formatted(codeJson);
            evaluate(expression);
        }

        private boolean waitChallengeGone(long timeoutMillis) throws Exception {
            long deadline = System.currentTimeMillis() + timeoutMillis;
            while (System.currentTimeMillis() < deadline) {
                Object present = evaluate("""
                        (function(){
                          var t=(document.body&&document.body.innerText||'').toLowerCase();
                          return /验证码|captcha|verify|安全验证/.test(t)
                            || !!document.querySelector('img[src*="captcha"],input[name*="captcha"]');
                        })()
                        """);
                if (!Boolean.TRUE.equals(present)) {
                    return true;
                }
                Thread.sleep(400);
            }
            return false;
        }

        private void click(double xRatio, double yRatio) {
            Object widthValue = evaluate("window.innerWidth");
            Object heightValue = evaluate("window.innerHeight");
            double width = widthValue instanceof Number number ? number.doubleValue() : 1280;
            double height = heightValue instanceof Number number ? number.doubleValue() : 1800;
            int x = (int) Math.round(Math.max(0, Math.min(1, xRatio)) * width);
            int y = (int) Math.round(Math.max(0, Math.min(1, yRatio)) * height);
            send("Input.dispatchMouseEvent", Map.of("type", "mouseMoved", "x", x, "y", y));
            send("Input.dispatchMouseEvent", Map.of("type", "mousePressed", "x", x, "y", y,
                    "button", "left", "clickCount", 1));
            send("Input.dispatchMouseEvent", Map.of("type", "mouseReleased", "x", x, "y", y,
                    "button", "left", "clickCount", 1));
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private void type(String text) {
            evaluate("""
                    (function(){
                      var el=document.activeElement;
                      if(el && (el.tagName==='INPUT' || el.tagName==='TEXTAREA')){
                        el.focus();
                      }
                      return document.activeElement && document.activeElement.tagName;
                    })()
                    """);
            send("Input.insertText", Map.of("text", text));
        }

        private CaptchaSessionVO view(String message) {
            return new CaptchaSessionVO(id, source, url, screenshot(), "PENDING", message);
        }

        private String screenshot() {
            Map<String, Object> result = send("Page.captureScreenshot",
                    Map.of("format", "png", "captureBeyondViewport", false));
            Object data = result.get("data");
            return data == null ? "" : "data:image/png;base64," + data;
        }

        private String cookies() {
            Map<String, Object> result = send("Network.getCookies", Map.of("urls", List.of(url)));
            Object value = result.get("cookies");
            if (!(value instanceof List<?> list)) {
                return "";
            }
            StringBuilder cookies = new StringBuilder();
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> cookie)) {
                    continue;
                }
                if (!cookies.isEmpty()) {
                    cookies.append("; ");
                }
                cookies.append(cookie.get("name")).append('=').append(cookie.get("value"));
            }
            return cookies.toString();
        }

        private String userAgent() {
            Object value = evaluate("navigator.userAgent");
            return value == null ? "" : String.valueOf(value);
        }

        private Object evaluate(String expression) {
            Map<String, Object> result = send("Runtime.evaluate", Map.of(
                    "expression", expression, "returnByValue", true, "awaitPromise", true));
            Object resultNode = result.get("result");
            if (resultNode instanceof Map<?, ?> map) {
                return map.get("value");
            }
            return null;
        }

        private Map<String, Object> send(String method, Map<String, Object> params) {
            long id = commandIds.incrementAndGet();
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("id", id);
            payload.put("method", method);
            payload.put("params", params);
            CompletableFuture<Map<String, Object>> future = new CompletableFuture<>();
            pending.put(id, future);
            try {
                webSocket.sendText(JsonUtils.toJson(payload), true).get(10, TimeUnit.SECONDS);
                return future.get(20, TimeUnit.SECONDS);
            } catch (Exception e) {
                pending.remove(id);
                throw new IllegalStateException("CDP command failed: " + method, e);
            }
        }

        private final class CdpListener implements java.net.http.WebSocket.Listener {

            private final StringBuilder textBuffer = new StringBuilder();

            @Override
            public void onOpen(java.net.http.WebSocket webSocket) {
                webSocket.request(1);
            }

            @Override
            public CompletableFuture<?> onText(java.net.http.WebSocket webSocket, CharSequence data,
                                               boolean last) {
                textBuffer.append(data);
                if (last) {
                    String message = textBuffer.toString();
                    textBuffer.setLength(0);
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
                    }
                } catch (RuntimeException e) {
                    log.debug("parse cdp message failed, reason={}", e.getMessage());
                }
            }
        }

        private void close() {
            try {
                if (webSocket != null) {
                    webSocket.sendClose(java.net.http.WebSocket.NORMAL_CLOSURE, "close");
                }
            } catch (RuntimeException ignored) {
                log.debug("close captcha websocket failed");
            }
            if (process != null) {
                ProcessHandle handle = process.toHandle();
                handle.descendants().forEach(ProcessHandle::destroyForcibly);
                handle.destroyForcibly();
            }
            if (holdBrowserSlot) {
                holdBrowserSlot = false;
                browserPageFetcher.releaseBrowserSlot();
            }
        }

        private String safeName(String value) {
            return value == null ? "source" : value.replaceAll("[^a-zA-Z0-9._-]", "_");
        }
    }
}
