package com.elaina.search.script;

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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import com.elaina.search.config.ScriptProperties;
import com.elaina.search.utils.JsonUtils;
import com.elaina.search.utils.NetUtils;
import com.elaina.search.utils.SsrfUtils;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.graalvm.polyglot.HostAccess;

/**
 * 脚本沙箱内的受限 HTTP 客户端（主机对象）
 * 安全与治理约束（A4.1 §9.3 L2）：
 * 仅暴露 GET（脚本只做数据拉取，不做写操作）
 * 域名必须命中白名单（SSRF 防护），http 自动升级 https
 * 不跟随重定向（脚本可显式对升级后的 URL 重试）
 * 单次执行请求数上限 + 每主机令牌桶限速 + 响应缓存（防压垮源站）
 * 响应体截断至 maxBodySize；Content-Type 白名单；连接/读取超时独立于脚本执行超时
 *
 *
 * @author elaina
 */
@Slf4j
public class ScriptHttpClient {

    /**
     * 响应结构：序列化为 JSON 后交给脚本（JSON.parse 后取 status/body/headers）
     * <p>headers 为小写键的响应头（首个值），供脚本读取分页元信息（如 x-wp-totalpages）。</p>
     */
    record ScriptHttpResponse(int status, String body, Map<String, String> headers) {
    }

    /**
     * 允许的响应类型：文本 / JSON / XML 各类变体（数据抓取场景），拒绝图片/视频等二进制大文件
     */
    private boolean isAllowedContentType(String contentType) {
        if (contentType.isEmpty() || contentType.startsWith("text/")) {
            return true;
        }
        return contentType.contains("json") || contentType.contains("xml");
    }

    private final HttpClient httpClient;

    private final ScriptProperties properties;

    private final ScriptEgressGuard egressGuard;

    private final Set<String> allowedHosts;

    /**
     * 脚本自身声明的域名白名单（meta.allowedHosts）：AI 生成的新源脚本在此声明目标站点，
     * 运行时与全局白名单取并集放行；SSRF 仍始终拦截内网/保留地址。
     */
    private final Set<String> scriptAllowedHosts;

    /**
     * 单次执行（本实例生命周期）的出网请求计数
     */
    private final AtomicInteger requestCounter = new AtomicInteger();

    public ScriptHttpClient(ScriptProperties properties, ScriptEgressGuard egressGuard, HttpClient httpClient) {
        this(properties, egressGuard, httpClient, null);
    }

    public ScriptHttpClient(ScriptProperties properties, ScriptEgressGuard egressGuard, HttpClient httpClient,
                            List<String> scriptAllowedHosts) {
        this.properties = properties;
        this.egressGuard = egressGuard;
        this.httpClient = httpClient;
        this.allowedHosts = properties.getAllowedHosts().stream()
                .map(host -> host.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        this.scriptAllowedHosts = scriptAllowedHosts == null ? Set.of()
                : scriptAllowedHosts.stream()
                        .filter(host -> host != null && !host.isBlank())
                        .map(host -> host.toLowerCase(Locale.ROOT))
                        .collect(Collectors.toSet());
    }

    /**
     * 无请求头的 GET（JS: var resp = JSON.parse(http.get(url)); resp.status / resp.body）
     */
    @HostAccess.Export
    public String get(String url) {
        return get(url, null);
    }

    /**
     * 带请求头的 GET，返回 JSON 字符串 {"status":200,"body":"..."}
     * 刻意返回 JSON 而非宿主对象：跨语言属性语义（EXPLICIT 导出 = 方法名）
     * 容易踩坑，JSON.parse 是脚本侧零歧义的统一约定。
     *
     * @param url     目标地址（http 自动升级 https，域名须在白名单）
     * @param headers 请求头（可为 null；凭据类头部仅存在于本次请求内存中）
     */
    @HostAccess.Export
    public String get(String url, Map<String, Object> headers) {
        URI uri = checkUrl(url);
        // 单次执行出网请求数上限（防脚本批量请求压垮源站）
        if (requestCounter.incrementAndGet() > properties.getEgressMaxRequestsPerExecution()) {
            throw new ScriptExecutionException("单次脚本执行出网请求数超限（上限 "
                    + properties.getEgressMaxRequestsPerExecution() + "）");
        }
        String cacheKey = buildCacheKey(uri.toString(), headers);
        ScriptEgressGuard.CachedBody cached = egressGuard.getCached(cacheKey);
        if (cached != null) {
            return JsonUtils.toJson(new ScriptHttpResponse(cached.status(), cached.body(), cached.headers()));
        }
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (!egressGuard.tryAcquire(host)) {
            throw new ScriptExecutionException("脚本请求过于频繁（主机限速）: " + host);
        }

        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMillis(properties.getHttpTimeoutMillis()))
                .header("User-Agent", defaultUa())
                .GET();
        if (headers != null) {
            // 请求头白名单：防止脚本篡改 Host/连接治理类底层头
            for (Map.Entry<String, Object> entry : headers.entrySet()) {
                String name = StringUtils.trim(entry.getKey());
                if (StringUtils.isEmpty(entry.getKey()) || FORBIDDEN_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
                    continue;
                }
                Object value = entry.getValue();
                if (value != null) {
                    builder.header(name, String.valueOf(value));
                }
            }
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
                throw new ScriptExecutionException("脚本 HTTP 响应类型不允许（非文本/JSON/XML）: " + contentType);
            }
            responseHeaders = response.headers().map().entrySet().stream()
                    .collect(Collectors.toMap(
                            entry -> entry.getKey().toLowerCase(Locale.ROOT),
                            entry -> entry.getValue().isEmpty() ? "" : entry.getValue().get(0),
                            (first, ignored) -> first));
            try (InputStream is = response.body()) {
                body = readCapped(is);
            }
            if (status == 200) {
                egressGuard.cache(cacheKey, status, body, responseHeaders);
            }
            log.debug("script http get status={} url={}", status, NetUtils.maskUrl(url));
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new ScriptExecutionException("脚本 HTTP 请求失败: " + NetUtils.maskUrl(url), e);
        }
        // record 直接走统一 JSON 工具：保证 body 内容被正确转义为合法 JSON
        return JsonUtils.toJson(new ScriptHttpResponse(status, body, responseHeaders));
    }

    /**
     * 白名单 + 协议升级校验；不合法直接抛业务异常
     */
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
        // 放行：全局白名单 ∪ 脚本自身声明的 allowedHosts（AI 新源脚本据此访问任意目标站点）
        if (!allowedHosts.contains(host) && !scriptAllowedHosts.contains(host)) {
            throw new ScriptExecutionException("脚本访问的域名不在白名单: " + host
                    + "（请在脚本 meta.allowedHosts 中声明该域名）");
        }
        // SSRF 兜底：无论是否声明，解析后为内网/保留地址一律拒绝
        if (!SsrfUtils.isPublicAddress(host)) {
            throw new ScriptExecutionException("脚本访问的目标地址非法（内网/保留地址）: " + host);
        }
        return uri;
    }

    /**
     * 读取响应体并截断至 maxBodySize
     */
    private String readCapped(InputStream is) throws IOException {
        byte[] bytes = is.readNBytes(properties.getMaxBodySize());
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private String buildCacheKey(String url, Map<String, Object> headers) {
        if (headers == null || headers.isEmpty()) {
            return url;
        }
        return url + "|" + new TreeMap<>(headers);
    }

    private String defaultUa() {
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/124.0 Safari/537.36";
    }

    /**
     * 禁止脚本自行设置的底层头（连接治理/安全相关）
     */
    private static final Set<String> FORBIDDEN_HEADERS = Set.of(
            "host", "content-length", "connection", "transfer-encoding", "upgrade");
}
