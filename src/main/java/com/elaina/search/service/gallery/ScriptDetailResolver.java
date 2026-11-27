package com.elaina.search.service.gallery;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.vo.content.GalleryDetailVO;
import com.elaina.search.script.image.ImageProxy;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.error.ScriptExecutionException;
import com.elaina.search.script.error.ScriptNoDetailException;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.utils.http.NetUtils;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 脚本 detail(url) 策略（优先级最高）：由脚本自行解析站点内页结构
 * 用户新增/非 WordPress 站点的正解；未实现 detail 的脚本自动跳过。
 *
 * @author elaina
 */
@Component
@Order(1)
@RequiredArgsConstructor
@Slf4j
public class ScriptDetailResolver implements GalleryDetailResolver {

    private final ScriptRegistry scriptRegistry;

    private final ImageProxy imageProxy;

    @Override
    @SuppressWarnings("unchecked")
    public GalleryDetailVO resolve(URI uri, SearchContext context) {
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        for (ScriptDefinition definition : scriptRegistry.getDefinitions()) {
            if (!definition.declaresDetail()) {
                continue;
            }
            List<String> declaredHosts = definition.meta().getAllowedHosts();
            if (declaredHosts != null && !declaredHosts.isEmpty()
                    && declaredHosts.stream().noneMatch(h -> h.equalsIgnoreCase(host))) {
                continue;
            }
            try {
                Map<String, Object> result = scriptRegistry.invokeDetail(
                        definition.meta().getName(), uri.toString(), context);
                GalleryDetailVO vo = toDetailVO(result, uri, definition.meta().getName());
                if (vo != null) {
                    return vo;
                }
            } catch (ScriptNoDetailException e) {
                // 声明了 detail 但运行时不可执行：跳过，交给下一个策略
                log.debug("script declared but has no detail, script={}", definition.meta().getName());
            } catch (ScriptExecutionException e) {
                log.warn("script detail failed, script={}, url={}, reason={}",
                        definition.meta().getName(), NetUtils.maskUrl(uri.toString()), e.getMessage());
            }
        }
        return null;
    }

    /**
     * 脚本 detail 返回结构 → 详情 VO（容错：items 支持对象数组或字符串数组）
     */
    @SuppressWarnings("unchecked")
    private GalleryDetailVO toDetailVO(Map<String, Object> result, URI uri, String sourceName) {
        Object rawItems = result == null ? null : result.get("items");
        if (!(rawItems instanceof List<?> list)) {
            return null;
        }
        List<GalleryDetailVO.MediaItem> items = new ArrayList<>();
        for (Object raw : list) {
            String type = "image";
            String url = null;
            if (raw instanceof Map<?, ?> map) {
                Map<String, Object> item = (Map<String, Object>) map;
                type = asString(item.get("type"));
                url = asString(item.get("url"));
            } else if (raw instanceof String s) {
                url = s;
            }
            if (url == null || !url.startsWith("http")) {
                continue;
            }
            String safeUrl = url.replace("http://", "https://");
            String normalizedType = "video".equalsIgnoreCase(type) ? "video" : "image";
            String displayUrl = "image".equals(normalizedType) && imageProxy.supports(safeUrl)
                    ? imageProxy.toDisplayUrl(safeUrl, null, sourceName) : null;
            items.add(GalleryDetailVO.MediaItem.builder()
                    .type(normalizedType)
                    .url(safeUrl)
                    .displayUrl(displayUrl)
                    .build());
        }
        if (items.isEmpty()) {
            return null;
        }
        String title = asString(result.get("title"));
        return GalleryDetailVO.builder()
                .title(title == null || title.isBlank() ? GalleryHtmlParser.fallbackTitle(uri) : title)
                .cover(asString(result.get("cover")))
                .total(items.size())
                .bookmarkCount(asLong(result.get("bookmarkCount")))
                .viewCount(asLong(result.get("viewCount")))
                .sourceUrl(asHttpUrl(result.get("sourceUrl")))
                .items(items)
                .build();
    }

    private Long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        String s = asString(value);
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            long parsed = Long.parseLong(s.trim());
            return parsed < 0 ? null : parsed;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String asHttpUrl(Object value) {
        String s = asString(value);
        return s != null && s.startsWith("http") ? s : null;
    }

    private String asString(Object value) {
        if (value == null) {
            return null;
        }
        String s = String.valueOf(value);
        return "null".equals(s) ? null : s.trim();
    }
}
