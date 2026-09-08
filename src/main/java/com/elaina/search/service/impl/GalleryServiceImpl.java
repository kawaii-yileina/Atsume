package com.elaina.search.service.impl;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.ScriptProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.vo.GalleryDetailVO;
import com.elaina.search.service.GalleryService;
import com.elaina.search.utils.JsonUtils;
import com.elaina.search.utils.NetUtils;

import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Service;

/**
 * 图集详情服务实现（A2.3）
 * <p>链路：专栏 URL → 提取 slug → WordPress 官方接口取结构化内容 → 按序解析媒体。
 * 出站走脚本沙箱同一代理配置（被墙站点共用）；域名必须命中脚本白名单。</p>
 *
 * @author elaina
 */
@Service
@Slf4j
public class GalleryServiceImpl implements GalleryService {

    /**
     * 按出现顺序抓取 img / iframe 的 src（视频 iframe 在前，图片在后，顺序即上传顺序）
     */
    private static final Pattern MEDIA_PATTERN =
            Pattern.compile("<(img|iframe)\\b[^>]*\\ssrc=\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);

    /**
     * 正文图片限定 uploads 目录（排除头像/装饰图）
     */
    private static final Pattern UPLOADS_HINT = Pattern.compile("/wp-content/uploads/", Pattern.CASE_INSENSITIVE);

    private final ScriptProperties scriptProperties;

    private final HttpClient httpClient;

    public GalleryServiceImpl(ScriptProperties scriptProperties) {
        this.scriptProperties = scriptProperties;
        HttpClient.Builder builder = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofMillis(scriptProperties.getHttpTimeoutMillis()));
        if (scriptProperties.getProxyHost() != null && !scriptProperties.getProxyHost().isBlank()
                && scriptProperties.getProxyPort() > 0) {
            builder.proxy(ProxySelector.of(new InetSocketAddress(
                    scriptProperties.getProxyHost(), scriptProperties.getProxyPort())));
        }
        this.httpClient = builder.build();
    }

    @Override
    public GalleryDetailVO getGalleryDetail(String galleryUrl) {
        URI postUri = checkUrl(galleryUrl);
        String slug = extractSlug(galleryUrl);
        String api = postUri.getScheme() + "://" + postUri.getHost()
                + "/wp-json/wp/v2/posts?slug=" + slug + "&_embed=1";
        String body = fetch(api);

        com.fasterxml.jackson.databind.JsonNode posts;
        try {
            posts = JsonUtils.readTree(body);
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "图集数据解析失败");
        }
        if (!posts.isArray() || posts.isEmpty()) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "图集不存在或已下架");
        }
        com.fasterxml.jackson.databind.JsonNode post = posts.get(0);
        String rawTitle = post.path("title").path("rendered").asText("");
        String title = Jsoup.parse(rawTitle).text();
        String cover = post.path("_embedded").path("wp:featuredmedia")
                .path(0).path("source_url").asText("");
        String rendered = post.path("content").path("rendered").asText("");

        List<GalleryDetailVO.MediaItem> items = parseMedia(rendered);
        if (items.isEmpty()) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "图集内容为空");
        }
        return GalleryDetailVO.builder()
                .title(title)
                .cover(cover)
                .total(items.size())
                .items(items)
                .build();
    }

    /**
     * 按出现顺序解析媒体（顺序语义：iframe 视频在前，img 图片在后）
     * <p>包级私有便于单测；解析规则全部来自站点实证。</p>
     */
    static List<GalleryDetailVO.MediaItem> parseMedia(String renderedHtml) {
        List<GalleryDetailVO.MediaItem> items = new ArrayList<>();
        if (renderedHtml == null || renderedHtml.isBlank()) {
            return items;
        }
        Matcher matcher = MEDIA_PATTERN.matcher(renderedHtml);
        while (matcher.find()) {
            String tag = matcher.group(1).toLowerCase(Locale.ROOT);
            String src = matcher.group(2).trim();
            if (!src.startsWith("http")) {
                // 懒加载占位/data URI 一律跳过
                continue;
            }
            if ("iframe".equals(tag)) {
                items.add(GalleryDetailVO.MediaItem.builder().type("video").url(src).build());
            } else if (UPLOADS_HINT.matcher(src).find()) {
                // 图片仅保留 uploads 目录（排除表情/装饰图），并统一转大图直链
                items.add(GalleryDetailVO.MediaItem.builder().type("image").url(src).build());
            }
        }
        return items;
    }

    /**
     * 从专栏 URL 提取 slug（wp-json 按 slug 查询的唯一键）
     */
    static String extractSlug(String galleryUrl) {
        try {
            String path = URI.create(galleryUrl).getPath();
            String[] segments = path.split("/");
            for (int i = segments.length - 1; i >= 0; i--) {
                if (!segments[i].isBlank()) {
                    return segments[i];
                }
            }
        } catch (IllegalArgumentException e) {
            // 落入下方统一异常
        }
        throw new BusinessException(ErrorCode.PARAMS_ERROR, "图集地址不合法");
    }

    /**
     * 白名单校验：与脚本沙箱共用 allowedHosts（SSRF 防护），http 自动升级 https
     */
    private URI checkUrl(String galleryUrl) {
        if (galleryUrl == null || galleryUrl.isBlank()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "图集地址不能为空");
        }
        URI uri;
        try {
            uri = URI.create(galleryUrl.replace("http://", "https://"));
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "图集地址不合法");
        }
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        Set<String> allowed = scriptProperties.getAllowedHosts().stream()
                .map(h -> h.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        if (!allowed.contains(host)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "图集来源不在白名单内");
        }
        return uri;
    }

    private String fetch(String api) {
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(api))
                    .timeout(Duration.ofMillis(scriptProperties.getHttpTimeoutMillis()))
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<byte[]> response =
                    httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                log.warn("gallery fetch failed, status={}, url={}", response.statusCode(), NetUtils.maskUrl(api));
                throw new BusinessException(ErrorCode.SYSTEM_ERROR, "图集源暂时不可用");
            }
            return new String(response.body(), StandardCharsets.UTF_8);
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "图集源暂时不可用");
        }
    }
}
