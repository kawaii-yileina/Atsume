package com.elaina.search.service.gallery;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.vo.content.GalleryDetailVO;

import org.jsoup.Jsoup;

/**
 * 图集详情 HTML/JSON 解析器（A2.3）：只负责"解析"，不发请求
 * 两种解析规则：WordPress 官方接口（uploads 目录 + iframe）与通用 HTML（懒加载属性 + 噪声过滤）。
 *
 * @author elaina
 */
public final class GalleryHtmlParser {

    /**
     * WordPress 正文：按出现顺序抓取 img / iframe 的 src（视频 iframe 在前，图片在后，顺序即上传顺序）
     */
    private static final Pattern WORDPRESS_MEDIA =
            Pattern.compile("<(img|iframe)\\b[^>]*\\ssrc=\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);

    /**
     * 通用解析：兼容懒加载属性（data-src/data-lazy-src/data-original），引号可单可双
     */
    private static final Pattern GENERIC_MEDIA = Pattern.compile(
            "<(img|iframe)\\b[^>]*?(?:data-src|data-lazy-src|data-original|src)\\s*=\\s*[\"']([^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE);

    /**
     * 正文图片限定 uploads 目录（排除头像/装饰图）
     */
    private static final Pattern UPLOADS_HINT = Pattern.compile("/wp-content/uploads/", Pattern.CASE_INSENSITIVE);

    /**
     * 通用解析时跳过的图片（占位图/图标/头像/装饰）
     */
    private static final Pattern IMAGE_NOISE = Pattern.compile(
            "blank|placeholder|spinner|loading|1x1|pixel|avatar|logo|sprite|icon|emoji|smiley|gravatar|\\.svg",
            Pattern.CASE_INSENSITIVE);

    /**
     * 页面标题标签
     */
    private static final Pattern TITLE_TAG =
            Pattern.compile("<title[^>]*>([\\s\\S]{0,200}?)</title>", Pattern.CASE_INSENSITIVE);

    private static final String HTTP_PREFIX = "http";

    private GalleryHtmlParser() {
    }

    /**
     * WordPress content.rendered → 媒体列表（iframe 视频 + uploads 图片，保持文档顺序）
     */
    public static List<GalleryDetailVO.MediaItem> parseWordPressMedia(String renderedHtml) {
        List<GalleryDetailVO.MediaItem> items = new ArrayList<>();
        if (renderedHtml == null || renderedHtml.isBlank()) {
            return items;
        }
        Matcher matcher = WORDPRESS_MEDIA.matcher(renderedHtml);
        while (matcher.find()) {
            String tag = matcher.group(1).toLowerCase(Locale.ROOT);
            String src = matcher.group(2).trim();
            if (!src.startsWith(HTTP_PREFIX)) {
                // 懒加载占位/data URI 一律跳过
                continue;
            }
            if ("iframe".equals(tag)) {
                items.add(media("video", src));
            } else if (UPLOADS_HINT.matcher(src).find()) {
                // 图片仅保留 uploads 目录（排除表情/装饰图）
                items.add(media("image", src));
            }
        }
        return items;
    }

    /**
     * 通用 HTML → 媒体列表（按文档顺序，过滤占位/图标/头像，去重）
     */
    public static List<GalleryDetailVO.MediaItem> parseGenericMedia(String html) {
        List<GalleryDetailVO.MediaItem> items = new ArrayList<>();
        if (html == null || html.isBlank()) {
            return items;
        }
        Set<String> seen = new LinkedHashSet<>();
        Matcher matcher = GENERIC_MEDIA.matcher(html);
        while (matcher.find()) {
            String tag = matcher.group(1).toLowerCase(Locale.ROOT);
            String src = matcher.group(2).trim();
            if (!src.startsWith(HTTP_PREFIX) || IMAGE_NOISE.matcher(src).find() || !seen.add(src)) {
                continue;
            }
            items.add(media("iframe".equals(tag) ? "video" : "image", src));
        }
        return items;
    }

    /**
     * 从专栏 URL 提取 slug（wp-json 按 slug 查询的唯一键）；去掉站点自定义的 .html/.php 后缀
     */
    public static String extractSlug(String galleryUrl) {
        try {
            String path = URI.create(galleryUrl).getPath();
            String[] segments = path.split("/");
            for (int i = segments.length - 1; i >= 0; i--) {
                if (!segments[i].isBlank()) {
                    return segments[i].replaceFirst("\\.(html?|php)$", "");
                }
            }
        } catch (IllegalArgumentException e) {
            // 落入下方统一异常
        }
        throw new BusinessException(ErrorCode.PARAMS_ERROR, "图集地址不合法");
    }

    /**
     * 提取页面 &lt;title&gt;（去标签与实体），无则返回 null
     */
    public static String extractHtmlTitle(String html) {
        if (html == null) {
            return null;
        }
        Matcher matcher = TITLE_TAG.matcher(html);
        return matcher.find() ? Jsoup.parse(matcher.group(1)).text() : null;
    }

    /**
     * 从 URL 末段兜底生成标题（去后缀、连字符转空格）
     */
    public static String fallbackTitle(URI uri) {
        String path = uri.getPath() == null ? "" : uri.getPath();
        int last = path.lastIndexOf('/');
        String tail = last >= 0 ? path.substring(last + 1) : path;
        tail = tail.replaceFirst("\\.(html?|php)$", "").replace('-', ' ').trim();
        return tail.isBlank() ? uri.getHost() : tail;
    }

    private static GalleryDetailVO.MediaItem media(String type, String url) {
        return GalleryDetailVO.MediaItem.builder()
                .type(type)
                .url(url.replace("http://", "https://"))
                .build();
    }
}
