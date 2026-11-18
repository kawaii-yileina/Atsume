package com.elaina.search.datasource.script;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.elaina.search.datasource.AbstractScriptDataSource;
import com.elaina.search.model.GalleryItem;
import com.elaina.search.script.image.ImageProxy;
import com.elaina.search.script.image.ScriptImageProxyPolicy;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.utils.text.UrlNormalizer;

/**
 * 图集数据源：把同一检索类型下的多个脚本结果合并为一类 GalleryItem。
 * 编排逻辑复用 AbstractScriptDataSource，这里只负责条目归一与图片代理装饰。
 *
 * @author elaina
 */
public class ScriptDataSource extends AbstractScriptDataSource<GalleryItem> {

    private final ImageProxy imageProxy;

    public ScriptDataSource(String type, ScriptRegistry scriptRegistry, ImageProxy imageProxy,
                            int failureSkipThreshold, int failureSkipCooldownMinutes) {
        super(type, scriptRegistry, failureSkipThreshold, failureSkipCooldownMinutes);
        this.imageProxy = imageProxy;
    }

    @Override
    protected List<GalleryItem> normalize(Map<String, Object> result, ScriptDefinition definition) {
        List<GalleryItem> items = new ArrayList<>();
        Object rawItems = result == null ? null : result.get("items");
        if (!(rawItems instanceof List<?> list)) {
            return items;
        }
        ScriptImageProxyPolicy proxyPolicy = new ScriptImageProxyPolicy(imageProxy, definition.meta());
        for (Object raw : list) {
            if (!(raw instanceof Map<?, ?> map)) {
                continue;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> item = (Map<String, Object>) map;
            String title = asString(item.get("title"));
            // 脚本输出进入前端前统一校验：只接受 http/https，阻断 javascript:/data: 等伪协议
            // 字段别名是有意保留的：脚本契约里详情页叫 url，早期脚本和 AI 生成的脚本常用 detailUrl；
            // 缩略图同理，thumbUrl 是标准名，coverUrl/image 是历史别名，按顺序取第一个合法值。
            String url = firstSafeUrl(item, "url", "detailUrl");
            String thumbUrl = firstSafeUrl(item, "thumbUrl", "coverUrl", "image");
            String sourceUrl = safeUrl(asString(item.get("sourceUrl")));
            String galleryUrl = safeUrl(asString(item.get("galleryUrl")));
            if (url == null && thumbUrl == null) {
                continue;
            }
            String kind = asString(item.get("kind"));
            GalleryItem galleryItem = GalleryItem.builder()
                    .kind("gallery".equals(kind) ? "gallery" : "image")
                    .title(title == null || title.isBlank() ? "（无标题）" : title)
                    .url(url)
                    .thumbUrl(thumbUrl)
                    .galleryUrl(galleryUrl)
                    .tags(asStringList(item.get("tags")))
                    .author(asString(item.get("author")))
                    .publishedAt(asString(item.get("publishedAt")))
                    .sourceName(displayNameOf(definition))
                    .sourceUrl(sourceUrl == null || sourceUrl.isBlank() ? url : sourceUrl)
                    .build();
            String imageUrl = thumbUrl == null || thumbUrl.isBlank() ? url : thumbUrl;
            // 代理取的是详情页主机而不是图片主机：像 pixiv 这类源校验的是 Referer 是否来自站点本身，
            // 图片来源域名（如 i.pximg.net）不能当作 Referer。依次从详情页、条目页、图集页找主机。
            String refererHost = refererHostOf(sourceUrl, url, galleryUrl);
            // displayUrl 只在命中脚本的代理配置时才有值，未配置代理时保持为空，
            // 前端回退直接使用 thumbUrl，避免多生成一层无意义的代理地址。
            String displayUrl = proxyPolicy.displayUrlFor(imageUrl, refererHost);
            if (displayUrl != null) {
                galleryItem.setDisplayUrl(displayUrl);
            }
            items.add(galleryItem);
        }
        return items;
    }

    private String asString(Object value) {
        if (value == null) {
            return null;
        }
        String s = String.valueOf(value);
        return "null".equals(s) ? null : s.trim();
    }

    /**
     * 只保留合法 http/https 地址，其余（javascript:/data:/相对路径）返回 null。
     */
    private String safeUrl(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return UrlNormalizer.isHttpUrl(value) ? value : null;
    }

    /**
     * 依次从详情页、条目页、图集页推导图片代理需要的 Referer 主机。
     * 顺序就是可信度顺序：详情页最贴近真实看图来源；全部解析失败时返回 null，
     * 代理侧按不带凭据处理，而不是拿图片域名硬凑一个 Referer。
     */
    private String refererHostOf(String... urls) {
        for (String value : urls) {
            if (value == null || value.isBlank()) {
                continue;
            }
            try {
                String host = java.net.URI.create(value).getHost();
                if (host != null && !host.isBlank()) {
                    return host.toLowerCase(java.util.Locale.ROOT);
                }
            } catch (RuntimeException ignored) {
                // 非法地址直接跳过，尝试下一个候选
            }
        }
        return null;
    }

    /**
     * 按候选字段顺序取第一个通过 safeUrl 校验的地址。
     */
    private String firstSafeUrl(Map<String, Object> item, String... keys) {
        for (String key : keys) {
            String url = safeUrl(asString(item.get(key)));
            if (url != null) {
                return url;
            }
        }
        return null;
    }

    private List<String> asStringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<String> tags = new ArrayList<>();
        for (Object raw : list) {
            String tag = asString(raw);
            if (tag != null && !tag.isBlank()) {
                tags.add(tag);
            }
            if (tags.size() >= 10) {
                break;
            }
        }
        return tags;
    }

}
