package com.elaina.search.script.media;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.utils.http.SafeHttpClientFactory;
import com.elaina.search.service.egress.EgressHostPolicy;
import com.elaina.search.service.script.ScriptCredentialService;
import com.elaina.search.utils.http.policy.RedirectPolicy;
import com.elaina.search.utils.http.policy.RedirectRunner;
import com.elaina.search.utils.http.policy.UrlMessages;
import com.elaina.search.utils.http.policy.UrlPolicy;
import com.elaina.search.utils.http.policy.UrlRejectedException;
import com.elaina.search.utils.http.policy.UrlSafety;

import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 本地视频代理：让播放地址与页面同源，解决 Anime4K WebGPU 读取视频纹理时的跨域限制；
 * 同时透传 Range/HEAD，支持拖动进度条，并在需要时注入站点 Referer 和用户凭据。
 *
 * 安全约束和图片代理一致：主机白名单 + 解析后公网校验 + 不自动跟随重定向（逐跳校验）；
 * 只允许视频、音频、m3u8 和二进制流，避免被当成通用开放代理。
 *
 * @author elaina
 */
@Service
@Slf4j
public class MediaProxyService {

    private static final String USER_AGENT = SafeHttpClientFactory.BROWSER_USER_AGENT;

    private static final int MAX_REDIRECTS = 3;

    private final ScriptProperties properties;

    private final ScriptCredentialService credentialService;

    private final EgressHostPolicy egressHostPolicy;

    private final HttpClient directClient;

    private final HttpClient proxyClient;

    public MediaProxyService(ScriptProperties properties,
                             ScriptCredentialService credentialService,
                             EgressHostPolicy egressHostPolicy) {
        this.properties = properties;
        this.credentialService = credentialService;
        this.egressHostPolicy = egressHostPolicy;
        this.directClient = buildClient(null);
        this.proxyClient = "manual".equalsIgnoreCase(properties.getProxyMode())
                && StrUtil.isNotBlank(properties.getProxyHost()) && properties.getProxyPort() > 0
                ? buildClient(new InetSocketAddress(properties.getProxyHost(), properties.getProxyPort()))
                : null;
    }

    private HttpClient buildClient(InetSocketAddress proxy) {
        HttpClient.Builder builder = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofMillis(Math.max(3_000L, properties.getHttpTimeoutMillis())));
        if (proxy != null) {
            builder.proxy(ProxySelector.of(proxy));
        } else {
            // 跟随用户的代理设置：system / direct / manual，直连列表统一生效。
            builder.proxy(SafeHttpClientFactory.selector(
                    properties.getProxyMode(), properties.getProxyHost(),
                    properties.getProxyPort(), properties.getProxyBypassHosts()));
        }
        if (SafeHttpClientFactory.sslContext() != null) {
            builder.sslContext(SafeHttpClientFactory.sslContext());
        }
        return builder.build();
    }

    /**
     * 打开媒体流。 playlist 结果会一次性读成文本并改写；普通视频返回未消费的输入流。
     */
    public MediaResponse open(String sourceUrl, String requestedCredentialHost,
                              String rangeHeader, boolean headOnly) {
        ThrowUtils.throwIf(!properties.isMediaProxyEnabled(), ErrorCode.OPERATION_ERROR, "视频代理未启用");
        ThrowUtils.throwIf(StrUtil.isBlank(sourceUrl), ErrorCode.PARAMS_ERROR, "视频地址不能为空");

        URI source = validateTarget(sourceUrl);
        String host = source.getHost().toLowerCase(Locale.ROOT);
        // 前端给的来源页只用于补 Referer；不在白名单时忽略，不能让整个播放失败。
        String credentialHost = host;
        if (StrUtil.isNotBlank(requestedCredentialHost)) {
            String candidate = requestedCredentialHost.trim().toLowerCase(Locale.ROOT);
            if (egressHostPolicy.isAllowed(candidate)) {
                credentialHost = candidate;
            } else {
                log.debug("media referer host not allowed, ignore, host={}", candidate);
            }
        }
        String credential = credentialService.getCredential(credentialHost);

        Fetched fetched = fetchWithRedirects(source, credentialHost, credential, rangeHeader, headOnly);
        HttpResponse<InputStream> response = fetched.response();
        try {
            String contentType = response.headers().firstValue("content-type")
                    .orElse("").split(";")[0].trim().toLowerCase(Locale.ROOT);
            if (isPlaylist(fetched.uri(), contentType)) {
                return readPlaylist(fetched, credentialHost, headOnly);
            }
            if (!isMediaContentType(contentType, fetched.uri())) {
                closeQuietly(response.body());
                log.warn("media proxy rejected content, host={}, type={}", fetched.uri().getHost(), contentType);
                throw new BusinessException(ErrorCode.OPERATION_ERROR,
                        "视频源返回了非媒体内容，可能已失效或需要验证");
            }
            return new MediaResponse(response.statusCode(), contentType,
                    response.headers().firstValueAsLong("content-length").orElse(-1L),
                    response.headers().firstValue("content-range").orElse(null),
                    response.headers().firstValue("accept-ranges").orElse("bytes"),
                    "private, max-age=300", headOnly ? null : response.body(), null);
        } catch (BusinessException e) {
            closeQuietly(response.body());
            throw e;
        } catch (RuntimeException e) {
            closeQuietly(response.body());
            log.warn("media proxy failed, url={}, reason={}", fetched.uri(), e.getMessage());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "视频拉取失败");
        }
    }

    private MediaResponse readPlaylist(Fetched fetched, String credentialHost, boolean headOnly) {
        HttpResponse<InputStream> response = fetched.response();
        if (headOnly) {
            closeQuietly(response.body());
            return new MediaResponse(response.statusCode(), "application/vnd.apple.mpegurl",
                    -1L, null, "none", "no-cache", null, new byte[0]);
        }
        byte[] bytes;
        try (InputStream raw = response.body();
             InputStream input = isGzip(response) ? new java.util.zip.GZIPInputStream(raw) : raw) {
            bytes = input.readNBytes(properties.getMediaPlaylistMaxBytes() + 1);
        } catch (IOException e) {
            log.warn("read media playlist failed, url={}, reason={}", fetched.uri(), e.getMessage());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "播放列表读取失败");
        }
        ThrowUtils.throwIf(bytes.length > properties.getMediaPlaylistMaxBytes(),
                ErrorCode.OPERATION_ERROR, "播放列表体积超限");
        String playlist = new String(bytes, StandardCharsets.UTF_8);
        String rewritten = HlsPlaylistRewriter.rewrite(playlist, fetched.uri(),
                target -> proxyUrl(target, credentialHost));
        byte[] rewrittenBytes = rewritten.getBytes(StandardCharsets.UTF_8);
        return new MediaResponse(response.statusCode(), "application/vnd.apple.mpegurl",
                rewrittenBytes.length, null, "none", "no-cache", null, rewrittenBytes);
    }

    private Fetched fetchWithRedirects(URI source, String credentialHost, String credential,
                                       String rangeHeader, boolean headOnly) {
        RedirectRunner.Outcome<HttpResponse<InputStream>> outcome;
        try {
            outcome = RedirectRunner.follow(source, RedirectPolicy.of(MAX_REDIRECTS),
                    this::validateTarget,
                    (uri, hop, previousStatus) -> {
                        HttpResponse<InputStream> response = clientFor(uri.getHost())
                                .send(buildRequest(uri, credentialHost, credential, rangeHeader, headOnly),
                                        HttpResponse.BodyHandlers.ofInputStream());
                        if (!RedirectPolicy.isRedirect(response.statusCode())) {
                            return new RedirectRunner.Response<>(response.statusCode(), null, response);
                        }
                        // 跳转中的响应体不会被使用，必须在这里关掉，否则连接泄漏
                        String location = response.headers().firstValue("location").orElse(null);
                        closeQuietly(response.body());
                        return new RedirectRunner.Response<>(response.statusCode(), location, null);
                    });
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("media proxy request failed, host={}, reason={}", source.getHost(), e.getMessage());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "视频拉取失败");
        }
        if (RedirectPolicy.isRedirect(outcome.response().status())) {
            ThrowUtils.throwIf(StrUtil.isBlank(outcome.response().location()),
                    ErrorCode.OPERATION_ERROR, "视频源重定向缺少地址");
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "视频源重定向次数过多");
        }
        return new Fetched(outcome.uri(), outcome.response().body());
    }

    private HttpRequest buildRequest(URI uri, String credentialHost, String credential,
                                     String rangeHeader, boolean headOnly) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMillis(Math.max(5_000L, properties.getHttpTimeoutMillis())))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "*/*");
        if (StrUtil.isNotBlank(rangeHeader)) {
            builder.header("Range", rangeHeader.trim());
        }
        // 同域直链也要带 Referer：KVS 这类站点会校验来源页，缺失时首跳就拒绝。
        if (StrUtil.isNotBlank(credentialHost)) {
            builder.header("Referer", "https://" + credentialHost + "/");
        }
        // 重定向可能换到 CDN 主机，只有目标仍属于凭据站点时才附带 Cookie
        if (StrUtil.isNotBlank(credential) && credentialAllowed(uri.getHost(), credentialHost)) {
            builder.header("Cookie", credential);
        }
        return headOnly
                ? builder.method("HEAD", HttpRequest.BodyPublishers.noBody()).build()
                : builder.GET().build();
    }

    private HttpClient clientFor(String host) {
        if (proxyClient == null) {
            return directClient;
        }
        // 直连列表按域名后缀匹配：`ffzy-online2.com` 也要覆盖 `vip.ffzy-online2.com`。
        // 只做 equals 会让 m3u8 CDN 仍然走代理，而该 CDN 对代理节点返回 403。
        if (SafeHttpClientFactory.hostBypassed(host, properties.getProxyBypassHosts())) {
            return directClient;
        }
        return proxyClient;
    }

    private URI validateTarget(String url) {
        try {
            return UrlSafety.require(url, mediaPolicy());
        } catch (UrlRejectedException e) {
            throw new BusinessException(e.forbidden()
                    ? ErrorCode.FORBIDDEN_ERROR : ErrorCode.PARAMS_ERROR, e.getMessage());
        }
    }

    private URI validateTarget(URI uri) {
        try {
            return UrlSafety.require(uri, mediaPolicy());
        } catch (UrlRejectedException e) {
            throw new BusinessException(e.forbidden()
                    ? ErrorCode.FORBIDDEN_ERROR : ErrorCode.PARAMS_ERROR, e.getMessage());
        }
    }

    /**
     * 视频出网策略：主机范围由 {@link EgressHostPolicy} 统一决定，
     * 这里只声明协议和提示文案，不再自己写白名单和 SSRF 判断。
     */
    private UrlPolicy mediaPolicy() {
        return UrlPolicy.builder(UrlMessages.of("视频地址")
                        .withScheme("仅支持 http/https 视频地址")
                        .withHostNotAllowed("视频主机不在白名单")
                        .withPrivateAddress("视频主机地址非法"))
                .hostRule(egressHostPolicy::isAllowed)
                .build();
    }

    /**
     * Cookie 只发给凭据所属站点或其子域，避免把用户会话泄露给第三方 CDN。
     */
    private boolean credentialAllowed(String host, String credentialHost) {
        if (host == null || credentialHost == null) {
            return false;
        }
        return host.equalsIgnoreCase(credentialHost) || host.endsWith("." + credentialHost);
    }

    private boolean isPlaylist(URI uri, String contentType) {
        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
        return path.endsWith(".m3u8") || contentType.contains("mpegurl");
    }

    private boolean isMediaContentType(String contentType, URI uri) {
        if (contentType.startsWith("video/") || contentType.startsWith("audio/")
                || contentType.equals("application/octet-stream")
                || contentType.equals("binary/octet-stream")) {
            return true;
        }
        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
        // HLS 的 AES 密钥和初始化数据经常没有 Content-Type，按文件名放行
        if (path.endsWith(".key") || path.endsWith(".bin")) {
            return !contentType.startsWith("text/html");
        }
        // 少数 CDN 不返回 Content-Type，按扩展名放行常见分片
        return contentType.isEmpty()
                && (path.endsWith(".ts") || path.endsWith(".m4s") || path.endsWith(".mp4")
                || path.endsWith(".m4a") || path.endsWith(".aac") || path.endsWith(".webm"));
    }

    private boolean isGzip(HttpResponse<InputStream> response) {
        return response.headers().firstValue("content-encoding")
                .map(value -> value.toLowerCase(Locale.ROOT).contains("gzip"))
                .orElse(false);
    }

    private String proxyUrl(URI target, String credentialHost) {
        String prefix = StrUtil.blankToDefault(properties.getMediaProxyUrlPrefix(), "/api")
                .replaceAll("/+$", "");
        String url = prefix + "/media/proxy?src="
                + URLEncoder.encode(target.toString(), StandardCharsets.UTF_8);
        return url + "&referer=" + URLEncoder.encode(credentialHost, StandardCharsets.UTF_8);
    }

    private void closeQuietly(InputStream input) {
        if (input == null) {
            return;
        }
        try {
            input.close();
        } catch (IOException ignored) {
            log.debug("close media stream failed");
        }
    }

    /**
     * 上游响应和最终地址（可能经过重定向）。
     */
    private record Fetched(URI uri, HttpResponse<InputStream> response) {
    }

    /**
     * 代理返回结构：playlistBody 非空表示 m3u8 文本，body 非空表示待流式转发的媒体流。
     */
    public record MediaResponse(int status, String contentType, long contentLength,
                                String contentRange, String acceptRanges, String cacheControl,
                                InputStream body, byte[] playlistBody) {

        public boolean isPlaylist() {
            return playlistBody != null;
        }
    }
}
