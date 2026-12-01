package com.elaina.search.script.media;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.script.ScriptLimits;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.script.CredentialHosts;
import com.elaina.search.utils.http.NetUtils;
import com.elaina.search.utils.http.SafeHttpClientFactory;
import com.elaina.search.utils.http.egress.EgressRequest;
import com.elaina.search.utils.http.egress.EgressResponse;
import com.elaina.search.utils.http.egress.EgressTransport;
import com.elaina.search.utils.http.egress.OkHttpEgressTransport;
import com.elaina.search.service.egress.EgressHostPolicy;
import com.elaina.search.service.script.ScriptCredentialService;
import com.elaina.search.utils.http.policy.RedirectPolicy;
import com.elaina.search.utils.http.policy.RedirectRunner;
import com.elaina.search.utils.http.policy.UrlMessages;
import com.elaina.search.utils.http.policy.UrlPolicy;
import com.elaina.search.utils.http.policy.UrlRejectedException;
import com.elaina.search.utils.http.policy.UrlSafety;

import org.apache.commons.lang3.StringUtils;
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

    /**
     * 视频是长连接，只在建连阶段限时；代理选择由统一选择器按域名决定，
     * 直连列表里的 CDN 不会被代理节点挡住。
     */
    private final EgressTransport transport;

    public MediaProxyService(ScriptProperties properties,
                             ScriptCredentialService credentialService,
                             EgressHostPolicy egressHostPolicy) {
        this.properties = properties;
        this.credentialService = credentialService;
        this.egressHostPolicy = egressHostPolicy;
        this.transport = OkHttpEgressTransport.forStreaming(
                Math.max(3_000L, ScriptLimits.HTTP_TIMEOUT_MILLIS),
                properties.getProxyMode(),
                properties.getProxyHost(),
                properties.getProxyPort(),
                ScriptLimits.PROXY_BYPASS_HOSTS);
    }

    /**
     * 打开媒体流。 playlist 结果会一次性读成文本并改写；普通视频返回未消费的输入流。
     */
    public MediaResponse open(String sourceUrl, String requestedCredentialHost, String sourceName,
                              String rangeHeader, boolean headOnly) {
        ThrowUtils.throwIf(!properties.isMediaProxyEnabled(), ErrorCode.OPERATION_ERROR, "视频代理未启用");
        ThrowUtils.throwIf(StringUtils.isBlank(sourceUrl), ErrorCode.PARAMS_ERROR, "视频地址不能为空");

        URI source = validateTarget(sourceUrl, sourceName);
        String host = source.getHost().toLowerCase(Locale.ROOT);
        // 前端给的来源页只用于补 Referer；不在白名单时忽略，不能让整个播放失败。
        String credentialHost = host;
        if (StringUtils.isNotBlank(requestedCredentialHost)) {
            String candidate = requestedCredentialHost.trim().toLowerCase(Locale.ROOT);
            if (egressHostPolicy.isAllowed(candidate, sourceName)) {
                credentialHost = candidate;
            } else {
                log.debug("media referer host not allowed, ignore, host={}", candidate);
            }
        }
        String credential = credentialService.getCredential(credentialHost);

        Fetched fetched = fetchWithRedirects(source, credentialHost, credential, rangeHeader,
                headOnly, sourceName);
        EgressResponse response = fetched.response();
        try {
            String contentType = response.header("content-type")
                    .split(";")[0].trim().toLowerCase(Locale.ROOT);
            if (isPlaylist(fetched.uri(), contentType)) {
                return readPlaylist(fetched, credentialHost, headOnly, sourceName);
            }
            if (!isMediaContentType(contentType, fetched.uri())) {
                closeQuietly(response.body());
                log.warn("media proxy rejected content, host={}, type={}", fetched.uri().getHost(), contentType);
                throw new BusinessException(ErrorCode.OPERATION_ERROR,
                        "视频源返回了非媒体内容，可能已失效或需要验证");
            }
            if (headOnly) {
                // HEAD 只回响应头，body 不会被 StreamingResponseBody 消费，
                // 这里必须主动关闭，否则上游连接不会归还连接池。
                closeQuietly(response.body());
                return new MediaResponse(response.status(), contentType,
                        response.contentLength(),
                        blankToNull(response.header("content-range")),
                        StringUtils.defaultIfBlank(response.header("accept-ranges"), "bytes"),
                        "private, max-age=300", null, null);
            }
            return new MediaResponse(response.status(), contentType,
                    response.contentLength(),
                    blankToNull(response.header("content-range")),
                    StringUtils.defaultIfBlank(response.header("accept-ranges"), "bytes"),
                    "private, max-age=300", response.body(), null);
        } catch (BusinessException e) {
            closeQuietly(response.body());
            throw e;
        } catch (RuntimeException e) {
            closeQuietly(response.body());
            log.warn("media proxy failed, url={}, reason={}",
                    NetUtils.maskUrl(fetched.uri().toString()), e.getMessage());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "视频拉取失败");
        }
    }

    private MediaResponse readPlaylist(Fetched fetched, String credentialHost, boolean headOnly,
                                       String sourceName) {
        EgressResponse response = fetched.response();
        if (headOnly) {
            closeQuietly(response.body());
            return new MediaResponse(response.status(), "application/vnd.apple.mpegurl",
                    -1L, null, "none", "no-cache", null, new byte[0]);
        }
        byte[] bytes;
        try (InputStream raw = response.body();
             InputStream input = isGzip(response) ? new java.util.zip.GZIPInputStream(raw) : raw) {
            bytes = input.readNBytes(ScriptLimits.MEDIA_PLAYLIST_MAX_BYTES + 1);
        } catch (IOException e) {
            log.warn("read media playlist failed, url={}, reason={}",
                    NetUtils.maskUrl(fetched.uri().toString()), e.getMessage());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "播放列表读取失败");
        }
        ThrowUtils.throwIf(bytes.length > ScriptLimits.MEDIA_PLAYLIST_MAX_BYTES,
                ErrorCode.OPERATION_ERROR, "播放列表体积超限");
        String playlist = new String(bytes, StandardCharsets.UTF_8);
        String rewritten = HlsPlaylistRewriter.rewrite(playlist, fetched.uri(),
                target -> proxyUrl(target, credentialHost, sourceName));
        byte[] rewrittenBytes = rewritten.getBytes(StandardCharsets.UTF_8);
        return new MediaResponse(response.status(), "application/vnd.apple.mpegurl",
                rewrittenBytes.length, null, "none", "no-cache", null, rewrittenBytes);
    }

    private Fetched fetchWithRedirects(URI source, String credentialHost, String credential,
                                       String rangeHeader, boolean headOnly, String sourceName) {
        RedirectRunner.Outcome<EgressResponse> outcome;
        try {
            outcome = RedirectRunner.follow(source, RedirectPolicy.of(MAX_REDIRECTS),
                    uri -> validateTarget(uri, sourceName),
                    (uri, hop, previousStatus) -> {
                        EgressResponse response = transport.send(
                                buildRequest(uri, credentialHost, credential, rangeHeader, headOnly));
                        if (!RedirectPolicy.isRedirect(response.status())) {
                            return new RedirectRunner.Response<>(response.status(), null, response);
                        }
                        // 跳转中的响应体不会被使用，必须在这里关掉，否则连接泄漏
                        String location = blankToNull(response.header("location"));
                        closeQuietly(response.body());
                        return new RedirectRunner.Response<>(response.status(), location, null);
                    });
        } catch (IOException e) {
            log.warn("media proxy request failed, host={}, reason={}", source.getHost(), e.getMessage());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "视频拉取失败");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("media proxy request interrupted, host={}", source.getHost());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "视频拉取被中断");
        }
        if (RedirectPolicy.isRedirect(outcome.response().status())) {
            ThrowUtils.throwIf(StringUtils.isBlank(outcome.response().location()),
                    ErrorCode.OPERATION_ERROR, "视频源重定向缺少地址");
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "视频源重定向次数过多");
        }
        return new Fetched(outcome.uri(), outcome.response().body());
    }

    private EgressRequest buildRequest(URI uri, String credentialHost, String credential,
                                       String rangeHeader, boolean headOnly) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", USER_AGENT);
        headers.put("Accept", "*/*");
        // 媒体流要按原始字节转发：让 OkHttp 不要自动加 gzip，避免长度头和 Range 语义错乱。
        headers.put("Accept-Encoding", "identity");
        if (StringUtils.isNotBlank(rangeHeader)) {
            headers.put("Range", rangeHeader.trim());
        }
        // 同域直链也要带 Referer：KVS 这类站点会校验来源页，缺失时首跳就拒绝。
        if (StringUtils.isNotBlank(credentialHost)) {
            headers.put("Referer", "https://" + credentialHost + "/");
        }
        // 重定向可能换到 CDN 主机，只有目标仍属于凭据站点时才附带 Cookie
        if (StringUtils.isNotBlank(credential) && credentialAllowed(uri.getHost(), credentialHost)) {
            headers.put("Cookie", credential);
        }
        return new EgressRequest(headOnly ? "HEAD" : "GET", uri, headers, null);
    }

    private URI validateTarget(String url, String sourceName) {
        try {
            return UrlSafety.require(url, mediaPolicy(sourceName));
        } catch (UrlRejectedException e) {
            throw new BusinessException(e.forbidden()
                    ? ErrorCode.FORBIDDEN_ERROR : ErrorCode.PARAMS_ERROR, e.getMessage());
        }
    }

    private URI validateTarget(URI uri, String sourceName) {
        try {
            return UrlSafety.require(uri, mediaPolicy(sourceName));
        } catch (UrlRejectedException e) {
            throw new BusinessException(e.forbidden()
                    ? ErrorCode.FORBIDDEN_ERROR : ErrorCode.PARAMS_ERROR, e.getMessage());
        }
    }

    /**
     * 视频出网策略：主机范围由 {@link EgressHostPolicy} 统一决定，
     * 这里只声明协议和提示文案，白名单与 SSRF 判断由 EgressHostPolicy 统一完成。
     */
    private UrlPolicy mediaPolicy(String sourceName) {
        return UrlPolicy.builder(UrlMessages.of("视频地址")
                        .withScheme("仅支持 http/https 视频地址")
                        .withHostNotAllowed("视频主机不在白名单")
                        .withPrivateAddress("视频主机地址非法"))
                .hostRule(host -> egressHostPolicy.isAllowed(host, sourceName))
                .build();
    }

    /**
     * Cookie 只发给凭据所属站点或其子域，避免把用户会话泄露给第三方 CDN。
     */
    private boolean credentialAllowed(String host, String credentialHost) {
        // 与脚本 HTTP、图片代理共用同一套“同主机或子域”规则，避免三处判断漂移。
        return CredentialHosts.covers(host, credentialHost);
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

    private boolean isGzip(EgressResponse response) {
        return response.header("content-encoding").toLowerCase(Locale.ROOT).contains("gzip");
    }

    private String blankToNull(String value) {
        return StringUtils.isBlank(value) ? null : value;
    }

    private String proxyUrl(URI target, String credentialHost, String sourceName) {
        String prefix = StringUtils.defaultIfBlank(ScriptLimits.MEDIA_PROXY_URL_PREFIX, "/api")
                .replaceAll("/+$", "");
        String url = prefix + "/media/proxy?src="
                + URLEncoder.encode(target.toString(), StandardCharsets.UTF_8);
        url += "&referer=" + URLEncoder.encode(credentialHost, StandardCharsets.UTF_8);
        if (StringUtils.isNotBlank(sourceName)) {
            url += "&source=" + URLEncoder.encode(sourceName, StandardCharsets.UTF_8);
        }
        return url;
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
    private record Fetched(URI uri, EgressResponse response) {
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
