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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.search.limits.CrawlerLimits;
import com.elaina.search.datasource.web.browser.BrowserPageFetcher;
import com.elaina.search.datasource.web.browser.BrowserProxyPool;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.vo.captcha.CaptchaSessionVO;
import com.elaina.search.script.engine.ScriptCookieStore;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.utils.http.policy.UrlMessages;
import com.elaina.search.utils.http.policy.UrlPolicy;
import com.elaina.search.utils.http.policy.UrlRejectedException;
import com.elaina.search.utils.http.policy.UrlSafety;
import com.elaina.search.utils.text.JsonUtils;
import com.fasterxml.jackson.databind.JsonNode;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 人工验证会话：拉起本机可见的 Chrome/Edge，让用户直接在浏览器窗口里完成验证，
 * 完成后由本服务通过 CDP 读取该站点的 Cookie 和 UA，写入脚本 Cookie 存储。
 *
 * 为什么用可见浏览器而不是无头截图：滑块、点选、Turnstile 等验证依赖真实渲染、
 * 鼠标轨迹和 WebGL，截图回传很难通过；可见窗口由用户本人操作，成功率最高。
 *
 * @author elaina
 */
@Slf4j
@Service
public class CaptchaSessionService {

    /**
     * 用户过验证需要时间，给 10 分钟；超时自动关闭浏览器并释放占用。
     */
    private static final long SESSION_TTL_MILLIS = 10 * 60_000L;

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

    /**
     * 打开可见浏览器窗口并导航到验证页面。
     */
    public CaptchaSessionVO start(String source, String url) {
        ThrowUtils.throwIf(!browserPageFetcher.available(), ErrorCode.OPERATION_ERROR,
                "浏览器验证未启用，请先安装 Chrome 或 Edge");
        String safeSource = source == null || source.isBlank() ? "script" : source.trim();
        String canonicalSource = resolveSource(safeSource);
        String host = validateSourceHost(canonicalSource, url);
        validateUrl(url);
        cleanupExpired();
        ThrowUtils.throwIf(!browserPageFetcher.tryAcquireBrowserSlot(), ErrorCode.OPERATION_ERROR,
                "浏览器并发已满，请稍后重试");
        String id = UUID.randomUUID().toString();
        Session session = new Session(id, canonicalSource, url, host,
                Instant.now().plusMillis(SESSION_TTL_MILLIS), browserPageFetcher);
        try {
            session.start(browserPageFetcher, proxyPool);
            session.holdBrowserSlot = true;
            sessions.put(id, session);
            return session.view("PENDING", "已打开浏览器窗口，请在窗口中完成验证，然后点击“我已完成验证”");
        } catch (RuntimeException e) {
            if (session.holdBrowserSlot) {
                session.close();
            } else {
                browserPageFetcher.releaseBrowserSlot();
            }
            log.error("start captcha session failed, source={}, reason={}", source, e.getMessage(), e);
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "浏览器窗口启动失败");
        }
    }

    /**
     * 用户确认已经完成验证：读取 Cookie 并保存，随后关闭浏览器。
     */
    public CaptchaSessionVO complete(String id) {
        Session session = requireSession(id);
        if (!session.alive()) {
            removeAndClose(session);
            return new CaptchaSessionVO(id, session.source, session.url,
                    "EXPIRED", "浏览器窗口已关闭，请重新开始验证");
        }
        String cookies;
        try {
            cookies = session.cookies();
        } catch (RuntimeException e) {
            log.warn("read captcha cookies failed, id={}, reason={}", id, e.getMessage());
            return session.view("PENDING", "读取站点 Cookie 失败，请确认浏览器仍打开后重试");
        }
        if (cookies.isBlank()) {
            return session.view("PENDING", "还没有读取到该站点的 Cookie，请确认验证已通过后再点击一次");
        }
        String userAgent = session.userAgent();
        cookieStore.save(session.source, session.host, cookies, userAgent);
        removeAndClose(session);
        log.info("captcha verified, source={}, cookieCount={}",
                session.source, cookies.split(";").length);
        return new CaptchaSessionVO(id, session.source, session.url,
                "VERIFIED", "验证通过，Cookie 已保存，可以重新搜索");
    }

    /**
     * 轮询状态：浏览器被用户手动关闭时返回 EXPIRED，前端据此提示重新开始。
     */
    public CaptchaSessionVO status(String id) {
        cleanupExpired();
        Session session = sessions.get(id);
        if (session == null) {
            // 会话被超时清理时返回 EXPIRED 而不是报错，避免前端轮询反复弹出错误提示。
            return new CaptchaSessionVO(id, "", "", "EXPIRED", "验证会话已过期，请重新开始验证");
        }
        if (!session.alive()) {
            removeAndClose(session);
            return new CaptchaSessionVO(id, session.source, session.url,
                    "EXPIRED", "浏览器窗口已关闭，请重新开始验证");
        }
        String title = session.pageTitle();
        String message = title.isBlank()
                ? "浏览器窗口已打开，请完成验证后点击“我已完成验证”"
                : "当前页面：" + title + "，完成验证后点击“我已完成验证”";
        return session.view("PENDING", message);
    }

    public void cancel(String id) {
        Session session = requireSession(id);
        removeAndClose(session);
    }

    private void removeAndClose(Session session) {
        sessions.remove(session.id);
        session.close();
    }

    private Session requireSession(String id) {
        cleanupExpired();
        Session session = sessions.get(id);
        ThrowUtils.throwIf(session == null || session.expiresAt.isBefore(Instant.now()),
                ErrorCode.PARAMS_ERROR, "验证会话不存在或已过期");
        return session;
    }

    /**
     * 定期回收过期会话。
     *
     * 只依赖请求触发的清理不够：用户完成验证或直接关页面后不再有请求进来，
     * 带登录态的浏览器会一直开着并占住浏览器槽位，占满后验证码功能整体不可用。
     */
    @Scheduled(fixedDelay = 60_000L)
    public void cleanupExpired() {
        Instant now = Instant.now();
        sessions.entrySet().removeIf(entry -> {
            if (!entry.getValue().expiresAt.isBefore(now)) {
                return false;
            }
            log.info("captcha session expired, id={}, source={}",
                    entry.getValue().id, entry.getValue().source);
            try {
                entry.getValue().close();
            } catch (RuntimeException e) {
                // 单个会话关闭失败不能中断整轮回收，否则过期会话和浏览器槽位会一直泄漏。
                log.warn("captcha session close failed, id={}, reason={}",
                        entry.getValue().id, e.getClass().getSimpleName());
            }
            return true;
        });
    }

    /**
     * 把脚本名或展示名统一成脚本名。
     *
     * 搜索结果的来源字段是展示名（如“AGE动漫”），验证弹窗可能直接把它传进来；
     * Cookie 必须按脚本名保存，否则后续脚本 HTTP 读不到刚完成的验证。
     */
    private String resolveSource(String source) {
        if (scriptRegistry == null || ENGINE_HOSTS.containsKey(source)) {
            return source;
        }
        for (ScriptDefinition definition : scriptRegistry.getDefinitions()) {
            String name = definition.meta().getName();
            String displayName = definition.meta().getDisplayName();
            if (source.equals(name) || (displayName != null && source.equals(displayName))) {
                return name;
            }
        }
        throw new BusinessException(ErrorCode.PARAMS_ERROR, "验证来源不受支持");
    }

    /**
     * 校验验证地址确实属于该来源，返回规范化后的主机名供 Cookie 过滤使用。
     */
    private String validateSourceHost(String source, String url) {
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
        if (scriptRegistry == null) {
            return normalizedHost;
        }
        Set<String> engineHosts = ENGINE_HOSTS.get(source);
        if (engineHosts != null) {
            ThrowUtils.throwIf(engineHosts.stream().noneMatch(item -> item.equalsIgnoreCase(normalizedHost)),
                    ErrorCode.PARAMS_ERROR, "验证地址与来源不匹配");
            return normalizedHost;
        }
        for (ScriptDefinition definition : scriptRegistry.getDefinitions()) {
            if (!source.equals(definition.meta().getName())) {
                continue;
            }
            List<String> allowedHosts = definition.meta().getAllowedHosts();
            ThrowUtils.throwIf(allowedHosts == null
                            || !com.elaina.search.utils.http.NetUtils.hostAllowed(
                                    normalizedHost, allowedHosts),
                    ErrorCode.PARAMS_ERROR, "验证地址与脚本来源不匹配");
            return normalizedHost;
        }
        throw new BusinessException(ErrorCode.PARAMS_ERROR, "验证来源不受支持");
    }

    private void validateUrl(String url) {
        UrlPolicy policy = UrlPolicy.builder(UrlMessages.of("验证地址")
                        .withScheme("验证地址不安全")
                        .withMissingHost("验证地址不安全")
                        .withPrivateAddress("验证地址不安全"))
                .build();
        try {
            UrlSafety.require(url, policy);
        } catch (UrlRejectedException e) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, e.getMessage());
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

        /**
         * 目标站点主机，用于过滤掉浏览器里其他站点的 Cookie。
         */
        private final String host;

        private final Instant expiresAt;

        private final HttpClient httpClient = HttpClient.newHttpClient();

        private final AtomicLong commandIds = new AtomicLong();

        private final Map<Long, CompletableFuture<Map<String, Object>>> pending = new ConcurrentHashMap<>();

        private final BrowserPageFetcher browserPageFetcher;

        private Process process;

        private java.net.http.WebSocket webSocket;

        private boolean holdBrowserSlot;

        private Session(String id, String source, String url, String host,
                        Instant expiresAt, BrowserPageFetcher browserPageFetcher) {
            this.id = id;
            this.source = source;
            this.url = url;
            this.host = host;
            this.expiresAt = expiresAt;
            this.browserPageFetcher = browserPageFetcher;
        }

        /**
         * 启动可见浏览器。不能加 headless 和 disable-gpu：验证组件依赖真实渲染和 GPU 能力。
         */
        private void start(BrowserPageFetcher browser, BrowserProxyPool proxyPool) {
            Path profile = browser.profileRoot().resolve("captcha")
                    .resolve(safeName(source));
            try {
                Files.createDirectories(profile);
                int port = freePort();
                List<String> command = new ArrayList<>();
                command.add(browser.chromePath());
                command.add("--remote-debugging-port=" + port);
                command.add("--disable-dev-shm-usage");
                command.add("--disable-blink-features=AutomationControlled");
                command.add("--no-first-run");
                command.add("--no-default-browser-check");
                command.add("--hide-crash-restore-bubble");
                command.add("--disable-session-crashed-bubble");
                command.add("--window-size=1280,1000");
                command.add("--lang=" + CrawlerLimits.BROWSER_LANGUAGE);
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
                send("Page.navigate", Map.of("url", url));
                waitReady();
            } catch (Exception e) {
                close();
                throw new BusinessException(ErrorCode.OPERATION_ERROR, "浏览器验证会话启动失败");
            }
        }

        private boolean alive() {
            return process != null && process.isAlive() && webSocket != null;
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

        /**
         * 浏览器里所有 Cookie 中只保留与目标主机关联的部分，避免把无关站点会话写进脚本存储。
         */
        private String cookies() {
            Map<String, Object> result = send("Network.getCookies", Map.of());
            JsonNode node = JsonUtils.readTree(JsonUtils.toJson(result.get("cookies")));
            return CaptchaCookieCollector.toCookieHeader(node, host);
        }

        private String userAgent() {
            Object value = evaluate("navigator.userAgent");
            return value == null ? "" : String.valueOf(value);
        }

        /**
         * 页面标题只用于状态提示，给较短的超时，避免浏览器卡住时阻塞状态轮询。
         */
        private String pageTitle() {
            try {
                Object value = send("Runtime.evaluate", Map.of(
                                "expression", "document.title", "returnByValue", true), 3)
                        .get("result");
                if (value instanceof Map<?, ?> map && map.get("value") != null) {
                    String title = String.valueOf(map.get("value")).trim();
                    return title.length() > 80 ? title.substring(0, 80) : title;
                }
            } catch (RuntimeException e) {
                log.debug("read captcha page title failed, reason={}", e.getMessage());
            }
            return "";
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
            return send(method, params, 20);
        }

        private Map<String, Object> send(String method, Map<String, Object> params, long timeoutSeconds) {
            long id = commandIds.incrementAndGet();
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("id", id);
            payload.put("method", method);
            payload.put("params", params);
            CompletableFuture<Map<String, Object>> future = new CompletableFuture<>();
            pending.put(id, future);
            try {
                webSocket.sendText(JsonUtils.toJson(payload), true).get(10, TimeUnit.SECONDS);
                return future.get(timeoutSeconds, TimeUnit.SECONDS);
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
            // 先结束所有等待中的 CDP 命令，否则调用方会一直卡到各自的超时。
            pending.forEach((id, future) -> future.completeExceptionally(
                    new IllegalStateException("验证会话已关闭")));
            pending.clear();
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

        private CaptchaSessionVO view(String status, String message) {
            return new CaptchaSessionVO(id, source, url, status, message);
        }

        private String safeName(String value) {
            return value == null ? "source" : value.replaceAll("[^a-zA-Z0-9._-]", "_");
        }
    }
}
