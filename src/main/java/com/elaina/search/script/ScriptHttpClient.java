package com.elaina.search.script;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import com.elaina.search.config.ScriptProperties;
import com.elaina.search.utils.NetUtils;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.graalvm.polyglot.HostAccess;

/**
 * 脚本沙箱内的受限 HTTP 客户端（主机对象）
 * 安全约束：
 * 仅暴露 GET（脚本只做数据拉取，不做写操作）
 * 域名必须命中白名单（SSRF 防护），http 自动升级 https
 * 不跟随重定向（脚本可显式对升级后的 URL 重试）
 * 响应体截断至 maxBodySize；连接/读取超时独立于脚本执行超时
 *
 *
 * @author elaina
 */
@Slf4j
public class ScriptHttpClient {

    /**
     * 响应结构：序列化为 JSON 后交给脚本（JSON.parse 后取 status/body）
     */
    record ScriptHttpResponse(int status, String body) {
    }

    private final HttpClient httpClient;

    private final ScriptProperties properties;

    private final Set<String> allowedHosts;

    public ScriptHttpClient(ScriptProperties properties) {
        this.properties = properties;
        this.allowedHosts = properties.getAllowedHosts().stream()
                .map(host -> host.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        HttpClient.Builder builder = HttpClient.newBuilder()
                // 重定向必须回白名单复核，因此一律不自动跟随
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofMillis(properties.getHttpTimeoutMillis()));
        // 可选出站代理：被墙源（danbooru/pixiv/telegraph）经由代理访问
        if (properties.getProxyHost() != null && !properties.getProxyHost().isBlank()
                && properties.getProxyPort() > 0) {
            builder.proxy(ProxySelector.of(new InetSocketAddress(
                    properties.getProxyHost(), properties.getProxyPort())));
            log.info("script http outbound proxy enabled: {}:{}", properties.getProxyHost(),
                    properties.getProxyPort());
        }
        this.httpClient = builder.build();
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
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMillis(properties.getHttpTimeoutMillis()))
                .header("User-Agent", defaultUa())
                .GET();
        if (headers != null) {
            // 请求头白名单：防止脚本篡改 Host/Referer 之外的底层头导致异常行为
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
        try {
            HttpResponse<InputStream> response =
                    httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
            status = response.statusCode();
            try (InputStream is = response.body()) {
                body = readCapped(is);
            }
            log.debug("script http get status={} url={}", status, NetUtils.maskUrl(url));
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new ScriptExecutionException("脚本 HTTP 请求失败: " + NetUtils.maskUrl(url), e);
        }
        // record 直接走 Jackson：保证 body 内容被正确转义为合法 JSON
        try {
            return new ObjectMapper()
                    .writeValueAsString(new ScriptHttpResponse(status, body));
        } catch (IOException e) {
            throw new ScriptExecutionException("脚本 HTTP 响应序列化失败", e);
        }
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
        if (!allowedHosts.contains(host)) {
            throw new ScriptExecutionException("脚本访问的域名不在白名单: " + host);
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
