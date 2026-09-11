package com.elaina.search.datasource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.model.GalleryItem;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.script.ScriptDefinition;
import com.elaina.search.script.ScriptExecutionException;
import com.elaina.search.script.ScriptRegistry;
import com.elaina.search.script.image.ImageProxy;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 脚本数据源适配器：把 ScriptRegistry 中同类型的脚本搜索结果归一化为 GalleryItem
 * <p><b>多脚本合并语义：</b>同类型（如 illustration）下的多个脚本（danbooru/pixiv）
 * 按注册顺序依次执行，任一脚本失败只跳过自身（失败计数由注册器维护），不影响其余脚本。</p>
 *
 * <p>实例由装配类 ScriptDataSourceConfig 按类型工厂化创建
 * （一个 searchType 一个实例），仍走注册器自动发现，满足 OCP。</p>
 *
 * @author elaina
 */
@RequiredArgsConstructor
@Slf4j
public class ScriptDataSource implements TypedDataSource<GalleryItem> {

    /**
     * 单脚本单次返回的最大条目数（脚本返回更多时截断，防异常脚本拖垮聚合）
     */
    private static final int MAX_ITEMS_PER_SCRIPT = 50;

    private final String type;

    private final ScriptRegistry scriptRegistry;

    private final ImageProxy imageProxy;

    /**
     * 便捷构造（无图片代理，等价于空代理）；单测与默认装配使用
     */
    public ScriptDataSource(String type, ScriptRegistry scriptRegistry) {
        this(type, scriptRegistry, ImageProxy.IDENTITY);
    }

    @Override
    public String getType() {
        return type;
    }

    @Override
    public IPage<GalleryItem> doSearch(String searchText, long pageNum, long pageSize) {
        return doSearch(searchText, pageNum, pageSize, SearchContext.anonymous());
    }

    @Override
    public IPage<GalleryItem> doSearch(String searchText, long pageNum, long pageSize, SearchContext context) {
        // 找到声明了本类型且对当前用户可见的全部脚本（顺序 = 装载顺序，稳定）
        List<ScriptDefinition> definitions = scriptRegistry.getAccessibleDefinitions(context).stream()
                .filter(def -> def.meta().getSearchType().equals(type))
                .toList();
        Page<GalleryItem> page = new Page<>(pageNum, pageSize);
        if (definitions.isEmpty()) {
            log.warn("script datasource has no accessible scripts, type={}", type);
            return page;
        }
        List<GalleryItem> merged = new ArrayList<>();
        for (ScriptDefinition definition : definitions) {
            try {
                Map<String, Object> result = scriptRegistry.invokeSearch(
                        definition.meta().getName(), searchText, pageNum, null, context);
                merged.addAll(normalize(result, definition));
            } catch (ScriptExecutionException e) {
                // 单脚本失败隔离：记录并继续其余脚本（AI 诊断可读失败计数）
                log.warn("script source failed, type={}, script={}, reason={}",
                        type, definition.meta().getName(), e.getMessage());
            }
        }
        long recordCount = Math.min((long) merged.size(), pageSize);
        if (recordCount > 0) {
            page.setRecords(new ArrayList<>(merged.subList(0, (int) recordCount)));
        }
        // 渐进式总数：爬虫/脚本源拿不到全量 total（WP 头部/booru 均不可靠），
        // 约定 = 当前页之前的确切数 + 当前页 + 取满一页时预支下一页（>= 语义），
        // 让前端分页器"有下一页可点"；翻到空页时前端展示空态自然收敛
        boolean hasMore = (long) merged.size() >= pageSize;
        page.setTotal((pageNum - 1) * pageSize + recordCount + (hasMore ? pageSize : 0));
        return page;
    }

    /**
     * 脚本返回结构 → GalleryItem 列表（容错：字段缺失/类型漂移一律降级为空值）
     */
    @SuppressWarnings("unchecked")
    private List<GalleryItem> normalize(Map<String, Object> result, ScriptDefinition definition) {
        List<GalleryItem> items = new ArrayList<>();
        Object rawItems = result == null ? null : result.get("items");
        if (!(rawItems instanceof List<?> list)) {
            return items;
        }
        for (Object raw : list) {
            if (items.size() >= MAX_ITEMS_PER_SCRIPT) {
                break;
            }
            if (!(raw instanceof Map)) {
                continue;
            }
            Map<String, Object> item = (Map<String, Object>) raw;
            String title = asString(item.get("title"));
            String url = asString(item.get("url"));
            String thumbUrl = asString(item.get("thumbUrl"));
            String sourceUrl = asString(item.get("sourceUrl"));
            if ((url == null || url.isBlank()) && (thumbUrl == null || thumbUrl.isBlank())) {
                continue;
            }
            String kind = asString(item.get("kind"));
            GalleryItem galleryItem = GalleryItem.builder()
                    .kind("gallery".equals(kind) ? "gallery" : "image")
                    .title(title == null || title.isBlank() ? "（无标题）" : title)
                    .url(url)
                    .thumbUrl(thumbUrl)
                    .galleryUrl(asString(item.get("galleryUrl")))
                    .tags(asStringList(item.get("tags")))
                    .author(asString(item.get("author")))
                    .publishedAt(asString(item.get("publishedAt")))
                    .sourceName(definition.meta().getDisplayName())
                    .sourceUrl(sourceUrl == null || sourceUrl.isBlank() ? url : sourceUrl)
                    .build();
            // 展示地址（A4.1 §9.8）：需凭据的图片主机走服务端代理，否则原样
            String imageUrl = thumbUrl == null || thumbUrl.isBlank() ? url : thumbUrl;
            galleryItem.setDisplayUrl(imageProxy.toDisplayUrl(imageUrl));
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

    @SuppressWarnings("unchecked")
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
