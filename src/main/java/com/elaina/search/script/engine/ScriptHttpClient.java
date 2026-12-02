package com.elaina.search.script.engine;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import com.elaina.search.config.script.ScriptExecutionLimits;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.datasource.web.browser.BrowserChallengeDetector;
import com.elaina.search.datasource.web.browser.BrowserPageFetcher;
import com.elaina.search.model.captcha.CaptchaChallengeCollector;
import com.elaina.search.model.vo.captcha.CaptchaChallengeVO;
import com.elaina.search.script.CredentialHosts;
import com.elaina.search.script.error.ScriptExecutionException;
import com.elaina.search.service.egress.EgressAllowlistService;
import com.elaina.search.utils.http.NetUtils;
import com.elaina.search.utils.http.ResponseLimits;
import com.elaina.search.utils.http.egress.EgressRequest;
import com.elaina.search.utils.http.egress.EgressResponse;
import com.elaina.search.utils.http.egress.EgressTransport;
import com.elaina.search.utils.http.egress.NetworkRetry;
import com.elaina.search.utils.http.policy.RedirectPolicy;
import com.elaina.search.utils.http.policy.RedirectRunner;
import com.elaina.search.utils.http.policy.UrlMessages;
import com.elaina.search.utils.http.policy.UrlPolicy;
import com.elaina.search.utils.http.policy.UrlRejectedException;
import com.elaina.search.utils.http.policy.UrlSafety;
import com.elaina.search.utils.text.JsonUtils;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.graalvm.polyglot.HostAccess;

/**
 * 脚本沙箱内的受限 HTTP 客户端，支持域名白名单、SSRF 防护、Cookie 和浏览器回退。
 *
 * @author elaina
 */
@Slf4j
public class ScriptHttpClient {

    record ScriptHttpResponse(int status, String body, Map<String, String> headers) {
    }

    private final EgressTransport transport;

    private final ScriptProperties properties;

    private final ScriptExecutionLimits limits;

    private final ScriptEgressGuard egressGuard;

    private final Set<String> allowedHosts;

    private final Set<String> scriptAllowedHosts;

    private final BrowserPageFetcher browserPageFetcher;

    private final String sourceName;

    private final CaptchaChallengeCollector challengeCollector;

    private final ScriptCookieStore cookieStore;

    private final EgressAllowlistService egressAllowlist;

    /**
     * 用户凭据 Cookie，按凭据主机索引（来自凭据库，只发送给同主机或子域）
     */
    private final Map<String, String> credentials;

    private final AtomicInteger requestCounter = new AtomicInteger();

    /** 脚本级验证页忽略选择器/文案，来自 meta.challengeIgnoreSelectors / challengeIgnoreText */
    private final List<String> challengeIgnoreSelectors;

    private final List<String> challengeIgnoreText;

    /**
     * 本次执行的 HTTP 证据；为 null 时不记录
     */
    private final ScriptHttpEvidence evidence;

    public ScriptHttpClient(ScriptProperties properties, ScriptEgressGuard egressGuard,
                            EgressTransport transport, List<String> scriptAllowedHosts,
                            BrowserPageFetcher browserPageFetcher, String sourceName,
                            CaptchaChallengeCollector challengeCollector,
                            ScriptCookieStore cookieStore,
                            EgressAllowlistService egressAllowlist, Map<String, String> credentials,
                            List<String> challengeIgnoreSelectors, List<String> challengeIgnoreText,
                            ScriptExecutionLimits limits) {
        this(properties, egressGuard, transport, scriptAllowedHosts, browserPageFetcher, sourceName,
                challengeCollector, cookieStore, egressAllowlist, credentials,
                challengeIgnoreSelectors, challengeIgnoreText, null, limits);
    }

    public ScriptHttpClient(ScriptProperties properties, ScriptEgressGuard egressGuard,
                            EgressTransport transport, List<String> scriptAllowedHosts,
                            BrowserPageFetcher browserPageFetcher, String sourceName,
                            CaptchaChallengeCollector challengeCollector,
                            ScriptCookieStore cookieStore,
                            EgressAllowlistService egressAllowlist, Map<String, String> credentials,
                            List<String> challengeIgnoreSelectors, List<String> challengeIgnoreText,
                            ScriptHttpEvidence evidence, ScriptExecutionLimits limits) {
        this.properties = properties;
        this.limits = limits;
        this.egressGuard = egressGuard;
        this.transport = transport;
        this.browserPageFetcher = browserPageFetcher;
        this.sourceName = sourceName == null ? "script" : sourceName;
        this.challengeCollector = challengeCollector;
        this.cookieStore = cookieStore;
        this.egressAllowlist = egressAllowlist;
        this.credentials = credentials == null ? Map.of() : Map.copyOf(credentials);
        this.challengeIgnoreSelectors = challengeIgnoreSelectors == null
                ? List.of() : List.copyOf(challengeIgnoreSelectors);
        this.challengeIgnoreText = challengeIgnoreText == null
                ? List.of() : List.copyOf(challengeIgnoreText);
        this.evidence = evidence;
        this.allowedHosts = properties.getAllowedHosts().stream()
                .map(host -> host.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        this.scriptAllowedHosts = scriptAllowedHosts == null ? Set.of()
                : scriptAllowedHosts.stream()
                        .filter(StringUtils::isNotBlank)
                        .map(host -> host.toLowerCase(Locale.ROOT))
                        .collect(Collectors.toSet());
    }

    @HostAccess.Export
    public String get(String url) {
        return get(url, null);
    }

    @HostAccess.Export
    public String get(String url, Map<String, Object> headers) {
        return request(HttpMethod.GET, url, null, headers, null, true);
    }

    /**
     * 发送表单 POST。body 必须是字符串；默认 Content-Type 为
     * application/x-www-form-urlencoded，调用方可用 headers 覆盖。
     */
    @HostAccess.Export
    public String post(String url, String body) {
        return post(url, body, null);
    }

    @HostAccess.Export
    public String post(String url, String body, Map<String, Object> headers) {
        return request(HttpMethod.POST, url, body == null ? "" : body, headers,
                "application/x-www-form-urlencoded; charset=UTF-8", false);
    }

    /**
     * 发送 JSON POST。body 会被原样发送，不做 JSON 校验；
     * 调用方应当保证它是合法 JSON 字符串。
     */
    @HostAccess.Export
    public String postJson(String url, String body) {
        return postJson(url, body, null);
    }

    @HostAccess.Export
    public String postJson(String url, String body, Map<String, Object> headers) {
        return request(HttpMethod.POST, url, body == null ? "{}" : body, headers,
                "application/json; charset=UTF-8", false);
    }

    private String request(HttpMethod method, String url, String requestBody,
                           Map<String, Object> headers, String defaultContentType,
                           boolean browserFallbackAllowed) {
        // 一次脚本 HTTP 调用的统一入口：先限制请求体，再逐跳跟随重定向，
        // 最后统一记录证据、识别验证页并缓存可复用的 GET 结果。
        if (requestBody != null
                && requestBody.getBytes(StandardCharsets.UTF_8).length > limits.maxBodySize()) {
            throw new ScriptExecutionException("脚本 HTTP 请求体超过上限: "
                    + limits.maxBodySize() + " 字节");
        }
        URI start = checkUrl(url);
        // 跳转可能把 POST 降级成 GET，方法和请求体需要跨跳保存
        HttpMethod[] methodHolder = {method};
        String[] bodyHolder = {requestBody};
        // 已经用浏览器回退拿过页面时，不再对渲染结果做一次“验证页”判断，
        // 否则同一个页面会被回退两次
        boolean[] usedBrowserFallback = {false};

        RedirectRunner.Outcome<ScriptHttpResponse> outcome;
        try {
            outcome = RedirectRunner.follow(start, RedirectPolicy.of(MAX_REDIRECT_HOPS),
                    // 每一跳重新过白名单和 SSRF，防止用 302 把请求带到内网或未授权站点
                    uri -> checkUrl(uri.toString()),
                    (uri, hop, previousStatus) -> sendHop(uri, hop, previousStatus, methodHolder,
                            bodyHolder, headers, defaultContentType, browserFallbackAllowed,
                            usedBrowserFallback));
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            if (evidence != null) {
                evidence.recordNetworkFailure();
            }
            // 代理、TLS、DNS 等出网层故障也要能定位：只抛异常不在日志里留下上下文，
            // 生产上只能看到任务失败，无法判断卡在哪一层。
            log.warn("script http request failed, method={}, url={}, reason={}",
                    method, NetUtils.maskUrl(start.toString()), NetworkRetry.describe(e));
            throw new ScriptExecutionException("脚本 HTTP 请求失败: "
                    + NetUtils.maskUrl(start.toString()), e);
        }

        URI finalUri = outcome.uri();
        String finalUrl = finalUri.toString();
        ScriptHttpResponse response = outcome.response().body();
        int status = response.status();
        String contentType = response.headers().getOrDefault("content-type", "");
        if (evidence != null) {
            evidence.record(finalUri.getHost(), finalUri.getPath(),
                    NetUtils.maskQuery(finalUri.getRawQuery()), status, response.body(), contentType);
        }

        // 跳数用尽或 3xx 没有 Location：按历史行为把这次响应原样交给脚本
        if (RedirectPolicy.isRedirect(status)) {
            log.debug("script http redirect not followed, status={} url={}",
                    status, NetUtils.maskUrl(finalUrl));
            return JsonUtils.toJson(response);
        }

        if (status >= 200 && status < 300 && isHtml(contentType)
                && !usedBrowserFallback[0]
                && BrowserChallengeDetector.isChallenge(response.body(), challengeIgnoreSelectors,
                        challengeIgnoreText)) {
            if (browserFallbackAllowed) {
                ScriptHttpResponse browserResponse = browserFallback(finalUri);
                if (browserResponse != null) {
                    return JsonUtils.toJson(browserResponse);
                }
            }
            recordChallenge(finalUri);
            throw new ScriptExecutionException("目标站点需要人工验证: " + NetUtils.maskUrl(finalUrl));
        }
        // 401/403/429/503 也可能来自防盗链、限流或普通权限错误，不能直接当成
        // “需要人工验证”；只有响应体确实是验证页时才交给用户处理。
        if (status == 401 || status == 403 || status == 429 || status == 503) {
            // 只记录主机无法区分是首页、分类页还是某个接口被限流，保留路径便于定位
            String path = StringUtils.defaultIfBlank(finalUri.getRawPath(), "/");
            String query = NetUtils.maskQuery(finalUri.getRawQuery());
            log.warn("script http denied, method={}, status={}, url={}, path={}, query={}",
                    methodHolder[0], status, NetUtils.maskUrl(finalUrl), path, query);
        }
        // 只缓存 GET 200：POST 可能带副作用，重放会改变站点状态。
        if (status == 200 && methodHolder[0] == HttpMethod.GET) {
            egressGuard.cache(buildCacheKey(finalUrl, headers, cookieHeader(finalUri.getHost())), status,
                    response.body(), response.headers());
        }
        log.debug("script http {} status={} url={}", methodHolder[0], status,
                NetUtils.maskUrl(finalUrl));
        return JsonUtils.toJson(response);
    }

    /**
     * 发一跳请求：限流、缓存、请求头、响应读取都在这里完成。
     * 跳转本身交给 {@link RedirectRunner}，本方法不判断“要不要跟”。
     */
    private RedirectRunner.Response<ScriptHttpResponse> sendHop(URI current, int hop,
                                                                Integer previousStatus,
                                                                HttpMethod[] methodHolder,
                                                                String[] bodyHolder,
                                                                Map<String, Object> headers,
                                                                String defaultContentType,
                                                                boolean browserFallbackAllowed,
                                                                boolean[] usedBrowserFallback) {
        if (requestCounter.incrementAndGet() > limits.egressMaxRequestsPerExecution()) {
            throw new ScriptExecutionException("本次脚本执行请求数超过上限，上限 "
                    + limits.egressMaxRequestsPerExecution() + " 次");
        }
        // 301/302/303 按浏览器语义改 GET；307/308 保留原方法和请求体
        if (previousStatus != null && !RedirectPolicy.keepsMethod(previousStatus)) {
            methodHolder[0] = HttpMethod.GET;
            bodyHolder[0] = null;
        }
        HttpMethod method = methodHolder[0];
        String bodyToSend = bodyHolder[0];
        String host = current.getHost() == null ? "" : current.getHost().toLowerCase(Locale.ROOT);
        // 每一跳都按当前目标主机取 Cookie：跳转到第三方 CDN 时不能带上源站登录态。
        String cookie = cookieHeader(host);
        String cacheKey = null;
        if (method == HttpMethod.GET) {
            cacheKey = buildCacheKey(current.toString(), headers, cookie);
            ScriptEgressGuard.CachedBody cached = egressGuard.getCached(cacheKey);
            if (cached != null) {
                return new RedirectRunner.Response<>(cached.status(), null,
                        new ScriptHttpResponse(cached.status(), cached.body(), cached.headers()));
            }
        }
        if (!egressGuard.tryAcquire(host)) {
            throw new ScriptExecutionException("脚本访问目标站点过于频繁: " + host);
        }

        Map<String, String> requestHeaders = new LinkedHashMap<>();
        requestHeaders.put("User-Agent", userAgent(host));
        boolean hasContentType = false;
        // 脚本只能补充普通请求头；Host、Content-Length 等由传输层决定，
        // 允许覆盖会破坏白名单和长度校验。
        if (headers != null) {
            for (Map.Entry<String, Object> entry : headers.entrySet()) {
                String name = StringUtils.trim(entry.getKey());
                if (StringUtils.isBlank(entry.getKey())
                        || FORBIDDEN_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
                    continue;
                }
                Object value = entry.getValue();
                if (value != null) {
                    if ("content-type".equalsIgnoreCase(name)) {
                        hasContentType = true;
                    }
                    requestHeaders.put(name, String.valueOf(value));
                }
            }
        }
        if (!cookie.isBlank()) {
            requestHeaders.put("Cookie", cookie);
        }
        if (method == HttpMethod.POST && !hasContentType && defaultContentType != null) {
            requestHeaders.put("Content-Type", defaultContentType);
        }
        byte[] requestBody = method == HttpMethod.POST
                ? (bodyToSend == null ? new byte[0] : bodyToSend.getBytes(StandardCharsets.UTF_8))
                : null;

        EgressRequest request = new EgressRequest(method.name(), current, requestHeaders, requestBody);
        ScriptHttpResponse scriptResponse = null;
        IOException lastError = null;
        for (int attempt = 1; attempt <= NetworkRetry.MAX_ATTEMPTS; attempt++) {
            try {
                scriptResponse = sendOnce(request);
                break;
            } catch (ResponseLimits.ResponseTooLargeException e) {
                throw new ScriptExecutionException("脚本 HTTP 响应超过上限: "
                        + limits.maxBodySize() + " 字节");
            } catch (IOException e) {
                lastError = e;
                if (method != HttpMethod.GET || attempt >= NetworkRetry.MAX_ATTEMPTS
                        || !NetworkRetry.isConnectionReset(e)) {
                    break;
                }
                // 被复用的旧连接可能已经被对端关闭，换一条新连接再取一次；
                // 只对 GET 重试，POST 重放可能改变站点状态。
                log.info("script http retrying after connection reset, url={}, reason={}",
                        NetUtils.maskUrl(current.toString()), NetworkRetry.describe(e));
            }
        }
        if (scriptResponse == null) {
            // 浏览器回退成功说明页面本身可访问，之前那条连接失败不代表站点不可用，
            // 不能计入网络失败；只有回退也失败时才记录。
            if (browserFallbackAllowed) {
                ScriptHttpResponse browserResponse = browserFallback(current);
                if (browserResponse != null) {
                    usedBrowserFallback[0] = true;
                    return new RedirectRunner.Response<>(200, null, browserResponse);
                }
            }
            if (evidence != null) {
                evidence.recordNetworkFailure();
            }
            log.warn("script http transport failed, method={}, url={}, reason={}",
                    method, NetUtils.maskUrl(current.toString()), NetworkRetry.describe(lastError));
            throw new ScriptExecutionException("脚本 HTTP 请求失败: "
                    + NetUtils.maskUrl(current.toString()), lastError);
        }
        String location = scriptResponse.headers().get("location");
        return new RedirectRunner.Response<>(scriptResponse.status(), location, scriptResponse);
    }

    /**
     * 发一次请求并读完响应体。响应体必须在这里读完，重试才能覆盖读取阶段被重置的情况。
     */
    private ScriptHttpResponse sendOnce(EgressRequest request) throws IOException {
        try (EgressResponse response = transport.send(request)) {
            int status = response.status();
            String rawContentType = response.header("content-type");
            String contentType = rawContentType
                    .split(";")[0].trim().toLowerCase(Locale.ROOT);
            if (status >= 200 && status < 300 && !isAllowedContentType(contentType)) {
                throw new ScriptExecutionException("脚本 HTTP 响应类型不受支持，仅允许文本、JSON、XML: "
                        + contentType);
            }
            Map<String, String> responseHeaders = new LinkedHashMap<>(response.headers());
            String body;
            try (InputStream is = response.body()) {
                body = readCapped(is, rawContentType);
            }
            return new ScriptHttpResponse(status, body, responseHeaders);
        }
    }

    private enum HttpMethod {
        GET, POST
    }

    private ScriptHttpResponse browserFallback(URI uri) {
        if (browserPageFetcher == null || !browserPageFetcher.available()) {
            return null;
        }
        String rendered = browserPageFetcher.fetchHtml(uri.toString(),
                challengeIgnoreSelectors, challengeIgnoreText);
        if (rendered == null) {
            return null;
        }
        log.info("script browser fallback succeeded, url={}", NetUtils.maskUrl(uri.toString()));
        return new ScriptHttpResponse(200, rendered,
                Map.of("content-type", "text/html; charset=utf-8"));
    }

    private void recordChallenge(URI uri) {
        if (challengeCollector == null) {
            return;
        }
        challengeCollector.add(new CaptchaChallengeVO(UUID.randomUUID().toString(), sourceName,
                uri.toString(), null, "PENDING"));
    }

    private boolean isHtml(String contentType) {
        return StringUtils.isBlank(contentType)
                || contentType.startsWith("text/") || contentType.contains("html");
    }

    /**
     * 按目标主机取 Cookie：浏览器验证 Cookie 优先，其次是凭据库。
     *
     * 两者都只在该主机的父域链上命中时才返回，跳转到第三方站点时自然为空。
     */
    private String cookieHeader(String requestHost) {
        if (cookieStore != null) {
            String cookie = cookieStore.cookieHeader(sourceName, requestHost);
            if (StringUtils.isNotBlank(cookie)) {
                return cookie;
            }
        }
        String best = "";
        int bestHostLength = -1;
        for (Map.Entry<String, String> entry : credentials.entrySet()) {
            String credentialHost = entry.getKey();
            if (CredentialHosts.covers(requestHost, credentialHost)
                    && credentialHost.length() > bestHostLength) {
                best = entry.getValue();
                bestHostLength = credentialHost.length();
            }
        }
        return best;
    }

    private String userAgent(String requestHost) {
        if (cookieStore != null) {
            String verifiedUa = cookieStore.userAgent(sourceName, requestHost);
            if (StringUtils.isNotBlank(verifiedUa)) {
                return verifiedUa;
            }
        }
        return defaultUa();
    }

    private URI checkUrl(String url) {
        try {
            return UrlSafety.require(url, scriptRequestPolicy());
        } catch (UrlRejectedException e) {
            throw new ScriptExecutionException(e.getMessage());
        }
    }

    /**
     * 脚本出网策略：http 自动升 https；主机范围 = 全局白名单 ∪ 脚本声明 ∪ 实时白名单。
     */
    private UrlPolicy scriptRequestPolicy() {
        return UrlPolicy.builder(UrlMessages.of("脚本 HTTP URL")
                        .withHostNotAllowed("脚本访问的域名不在白名单内: {host}")
                        .withPrivateAddress("脚本访问的目标地址是内网或保留地址: {host}"))
                .upgradeHttpToHttps()
                .hostRule(this::requestHostAllowed)
                .build();
    }

    private boolean requestHostAllowed(String host) {
        boolean allowedByDynamic = egressAllowlist != null && egressAllowlist.isAllowed(host);
        return NetUtils.hostAllowed(host, allowedHosts)
                || NetUtils.hostAllowed(host, scriptAllowedHosts)
                || allowedByDynamic;
    }

    private boolean isAllowedContentType(String contentType) {
        if (contentType.isEmpty() || contentType.startsWith("text/")) {
            return true;
        }
        return contentType.contains("json") || contentType.contains("xml");
    }

    private String readCapped(InputStream is, String contentType) throws IOException {
        // 多读 1 字节以区分“正好读满”和“被截断”，超限时明确报错，避免脚本拿到半截 JSON。
        // 同时按响应头 charset 解码：GBK 站点固定 UTF-8 会变成乱码，正则直接失效。
        return ResponseLimits.readText(is, limits.maxBodySize(), contentType);
    }

    private String buildCacheKey(String url, Map<String, Object> headers, String cookie) {
        String key = url;
        if (headers != null && !headers.isEmpty()) {
            key += "|" + new TreeMap<>(headers);
        }
        if (StringUtils.isNotBlank(cookie)) {
            key += "|c" + cookie.hashCode();
        }
        return key;
    }

    private String defaultUa() {
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/124.0 Safari/537.36";
    }

    private static final Set<String> FORBIDDEN_HEADERS = Set.of(
            "host", "content-length", "connection", "transfer-encoding", "upgrade");

    private static final int MAX_REDIRECT_HOPS = 5;
}
