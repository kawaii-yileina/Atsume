package com.elaina.search.script.engine;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.datasource.web.browser.BrowserChallengeDetector;
import com.elaina.search.datasource.web.browser.BrowserPageFetcher;
import com.elaina.search.model.captcha.CaptchaChallengeCollector;
import com.elaina.search.model.vo.captcha.CaptchaChallengeVO;
import com.elaina.search.script.error.ScriptExecutionException;
import com.elaina.search.service.egress.EgressAllowlistService;
import com.elaina.search.utils.http.NetUtils;
import com.elaina.search.utils.http.SsrfUtils;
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

    private final HttpClient httpClient;

    private final ScriptProperties properties;

    private final ScriptEgressGuard egressGuard;

    private final Set<String> allowedHosts;

    private final Set<String> scriptAllowedHosts;

    private final BrowserPageFetcher browserPageFetcher;

    private final String sourceName;

    private final CaptchaChallengeCollector challengeCollector;

    private final ScriptCookieStore cookieStore;

    private final Long userId;

    private final EgressAllowlistService egressAllowlist;

    /**
     * 用户凭据 Cookie（来自凭据库，按脚本 allowedHosts 命中注入），可为空
     */
    private final String credentialCookie;

    private final AtomicInteger requestCounter = new AtomicInteger();

    public ScriptHttpClient(ScriptProperties properties, ScriptEgressGuard egressGuard,
                            HttpClient httpClient) {
        this(properties, egressGuard, httpClient, null);
    }

    public ScriptHttpClient(ScriptProperties properties, ScriptEgressGuard egressGuard,
                            HttpClient httpClient, List<String> scriptAllowedHosts) {
        this(properties, egressGuard, httpClient, scriptAllowedHosts, null, null, null, null, null);
    }

    public ScriptHttpClient(ScriptProperties properties, ScriptEgressGuard egressGuard,
                            HttpClient httpClient, List<String> scriptAllowedHosts,
                            BrowserPageFetcher browserPageFetcher, String sourceName,
                            CaptchaChallengeCollector challengeCollector,
                            ScriptCookieStore cookieStore, Long userId) {
        this(properties, egressGuard, httpClient, scriptAllowedHosts, browserPageFetcher,
                sourceName, challengeCollector, cookieStore, userId, null);
    }

    public ScriptHttpClient(ScriptProperties properties, ScriptEgressGuard egressGuard,
                            HttpClient httpClient, List<String> scriptAllowedHosts,
                            BrowserPageFetcher browserPageFetcher, String sourceName,
                            CaptchaChallengeCollector challengeCollector,
                            ScriptCookieStore cookieStore, Long userId,
                            EgressAllowlistService egressAllowlist) {
        this(properties, egressGuard, httpClient, scriptAllowedHosts, browserPageFetcher,
                sourceName, challengeCollector, cookieStore, userId, egressAllowlist, "");
    }

    public ScriptHttpClient(ScriptProperties properties, ScriptEgressGuard egressGuard,
                            HttpClient httpClient, List<String> scriptAllowedHosts,
                            BrowserPageFetcher browserPageFetcher, String sourceName,
                            CaptchaChallengeCollector challengeCollector,
                            ScriptCookieStore cookieStore, Long userId,
                            EgressAllowlistService egressAllowlist, String credentialCookie) {
        this.properties = properties;
        this.egressGuard = egressGuard;
        this.httpClient = httpClient;
        this.browserPageFetcher = browserPageFetcher;
        this.sourceName = sourceName == null ? "script" : sourceName;
        this.challengeCollector = challengeCollector;
        this.cookieStore = cookieStore;
        this.userId = userId;
        this.egressAllowlist = egressAllowlist;
        this.credentialCookie = credentialCookie == null ? "" : credentialCookie;
        this.allowedHosts = properties.getAllowedHosts().stream()
                .map(host -> host.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        this.scriptAllowedHosts = scriptAllowedHosts == null ? Set.of()
                : scriptAllowedHosts.stream()
                        .filter(host -> host != null && !host.isBlank())
                        .map(host -> host.toLowerCase(Locale.ROOT))
                        .collect(Collectors.toSet());
    }

    @HostAccess.Export
    public String get(String url) {
        return get(url, null);
    }

    @HostAccess.Export
    public String get(String url, Map<String, Object> headers) {
        URI current = checkUrl(url);
        String currentUrl = current.toString();
        for (int hop = 0; hop <= MAX_REDIRECT_HOPS; hop++) {
            if (requestCounter.incrementAndGet() > properties.getEgressMaxRequestsPerExecution()) {
                throw new ScriptExecutionException("本次脚本执行请求数超过上限，上限 "
                        + properties.getEgressMaxRequestsPerExecution() + " 次");
            }
            String cookie = cookieHeader();
            String cacheKey = buildCacheKey(current.toString(), headers, cookie);
            ScriptEgressGuard.CachedBody cached = egressGuard.getCached(cacheKey);
            if (cached != null) {
                return JsonUtils.toJson(new ScriptHttpResponse(cached.status(), cached.body(),
                        cached.headers()));
            }
            String host = current.getHost() == null ? "" : current.getHost().toLowerCase(Locale.ROOT);
            if (!egressGuard.tryAcquire(host)) {
                throw new ScriptExecutionException("脚本访问目标站点过于频繁: " + host);
            }

            HttpRequest.Builder builder = HttpRequest.newBuilder(current)
                    .timeout(Duration.ofMillis(properties.getHttpTimeoutMillis()))
                    .header("User-Agent", userAgent())
                    .GET();
            if (headers != null) {
                for (Map.Entry<String, Object> entry : headers.entrySet()) {
                    String name = StringUtils.trim(entry.getKey());
                    if (StringUtils.isEmpty(entry.getKey())
                            || FORBIDDEN_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
                        continue;
                    }
                    Object value = entry.getValue();
                    if (value != null) {
                        builder.header(name, String.valueOf(value));
                    }
                }
            }
            if (!cookie.isBlank()) {
                builder.header("Cookie", cookie);
            }
            int status;
            String body;
            Map<String, String> responseHeaders;
            try {
                HttpResponse<InputStream> response =
                        httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
                status = response.statusCode();
                String contentType = response.headers().firstValue("content-type").orElse("")
                        .split(";")[0].trim().toLowerCase(Locale.ROOT);
                if (status == 200 && !isAllowedContentType(contentType)) {
                    throw new ScriptExecutionException("脚本 HTTP 响应类型不受支持，仅允许文本、JSON、XML: "
                            + contentType);
                }
                responseHeaders = response.headers().map().entrySet().stream()
                        .collect(Collectors.toMap(
                                entry -> entry.getKey().toLowerCase(Locale.ROOT),
                                entry -> entry.getValue().isEmpty() ? "" : entry.getValue().get(0),
                                (first, ignored) -> first));
                try (InputStream is = response.body()) {
                    body = readCapped(is);
                }
                // 手动跟随重定向：HttpClient 配置为 Redirect.NEVER（安全默认），
                // 每一跳重新过 checkUrl（域名白名单 + SSRF）与频控，防止重定向绕过出网管控
                if (isRedirectStatus(status) && hop < MAX_REDIRECT_HOPS) {
                    String location = responseHeaders.get("location");
                    if (location != null && !location.isBlank()) {
                        current = checkUrl(current.resolve(location.trim()).toString());
                        currentUrl = current.toString();
                        log.debug("script http redirect {} -> {}", status, NetUtils.maskUrl(currentUrl));
                        continue;
                    }
                }
                if (isChallengeStatus(status) || (status == 200 && isHtml(contentType)
                        && BrowserChallengeDetector.isChallenge(body))) {
                    ScriptHttpResponse browserResponse = browserFallback(current);
                    if (browserResponse != null) {
                        return JsonUtils.toJson(browserResponse);
                    }
                    recordChallenge(current);
                    throw new ScriptExecutionException("目标站点需要人工验证: " + NetUtils.maskUrl(currentUrl));
                }
                if (status == 200) {
                    egressGuard.cache(cacheKey, status, body, responseHeaders);
                }
                log.debug("script http get status={} url={}", status, NetUtils.maskUrl(currentUrl));
            } catch (IOException | InterruptedException e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                ScriptHttpResponse browserResponse = browserFallback(current);
                if (browserResponse != null) {
                    return JsonUtils.toJson(browserResponse);
                }
                throw new ScriptExecutionException("脚本 HTTP 请求失败: " + NetUtils.maskUrl(currentUrl), e);
            }
            return JsonUtils.toJson(new ScriptHttpResponse(status, body, responseHeaders));
        }
        throw new ScriptExecutionException("脚本 HTTP 重定向次数超过上限: " + MAX_REDIRECT_HOPS);
    }

    private static boolean isRedirectStatus(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    private ScriptHttpResponse browserFallback(URI uri) {
        if (browserPageFetcher == null || !browserPageFetcher.available()) {
            return null;
        }
        String rendered = browserPageFetcher.fetchHtml(uri.toString());
        if (rendered == null) {
            return null;
        }
        log.info("script browser fallback succeeded, url={}", NetUtils.maskUrl(uri.toString()));
        return new ScriptHttpResponse(200, rendered,
                Map.of("content-type", "text/html; charset=utf-8"));
    }

    private void recordChallenge(URI uri) {
        if (challengeCollector == null || userId == null) {
            return;
        }
        challengeCollector.add(new CaptchaChallengeVO(UUID.randomUUID().toString(), sourceName,
                uri.toString(), null, "PENDING"));
    }

    private boolean isChallengeStatus(int status) {
        return status == 401 || status == 403 || status == 429 || status == 503;
    }

    private boolean isHtml(String contentType) {
        return contentType == null || contentType.isBlank()
                || contentType.startsWith("text/") || contentType.contains("html");
    }

    private String cookieHeader() {
        // 优先浏览器登录验证流（cookieStore），其次用户凭据库（脚本工坊"凭据"标签页保存）
        if (cookieStore != null) {
            String cookie = cookieStore.cookieHeader(sourceName, userId);
            if (cookie != null && !cookie.isBlank()) {
                return cookie;
            }
        }
        return credentialCookie;
    }

    private String userAgent() {
        if (cookieStore != null) {
            String verifiedUa = cookieStore.userAgent(sourceName, userId);
            if (verifiedUa != null && !verifiedUa.isBlank()) {
                return verifiedUa;
            }
        }
        return defaultUa();
    }

    private URI checkUrl(String url) {
        if (url == null || url.isBlank()) {
            throw new ScriptExecutionException("脚本 HTTP URL 为空");
        }
        URI uri;
        try {
            uri = URI.create(url.replace("http://", "https://"));
        } catch (IllegalArgumentException e) {
            throw new ScriptExecutionException("脚本 HTTP URL 非法");
        }
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (host.isBlank()) {
            throw new ScriptExecutionException("脚本 HTTP URL 缺少主机");
        }
        boolean allowedByDynamic = egressAllowlist != null && egressAllowlist.isAllowed(host);
        boolean allowedByStatic = NetUtils.hostAllowed(host, allowedHosts)
                || NetUtils.hostAllowed(host, scriptAllowedHosts);
        if (!allowedByStatic && !allowedByDynamic) {
            throw new ScriptExecutionException("脚本访问的域名不在白名单内: " + host
                    + "，请检查脚本 meta.allowedHosts 和出网白名单");
        }
        if (!SsrfUtils.isPublicAddress(host)) {
            throw new ScriptExecutionException("脚本访问的目标地址是内网或保留地址: " + host);
        }
        return uri;
    }

    private boolean isAllowedContentType(String contentType) {
        if (contentType.isEmpty() || contentType.startsWith("text/")) {
            return true;
        }
        return contentType.contains("json") || contentType.contains("xml");
    }

    private String readCapped(InputStream is) throws IOException {
        byte[] bytes = is.readNBytes(properties.getMaxBodySize());
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private String buildCacheKey(String url, Map<String, Object> headers, String cookie) {
        String key = url;
        if (headers != null && !headers.isEmpty()) {
            key += "|" + new TreeMap<>(headers);
        }
        if (cookie != null && !cookie.isBlank()) {
            key += "|u" + userId + "|c" + cookie.hashCode();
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
