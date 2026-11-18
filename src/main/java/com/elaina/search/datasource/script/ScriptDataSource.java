package com.elaina.search.datasource.script;
import com.elaina.search.config.script.ScriptDataSourceConfig;
import com.elaina.search.datasource.SourceOption;
import com.elaina.search.datasource.TypedDataSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.model.GalleryItem;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.dto.search.SearchFilters;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.error.ScriptExecutionException;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.image.ImageProxy;
import com.elaina.search.utils.text.UrlNormalizer;

import lombok.extern.slf4j.Slf4j;

/**
 * 脚本数据源适配器：把 ScriptRegistry 中同类型的脚本搜索结果归一化为 GalleryItem
 * 多脚本合并语义：同类型（如 illustration）下的多个脚本（danbooru/pixiv）
 * 按注册顺序依次执行，任一脚本失败只跳过自身（失败计数由注册器维护），不影响其余脚本。
 *
 * 实例由装配类 ScriptDataSourceConfig 按类型工厂化创建
 * （一个 searchType 一个实例），仍走注册器自动发现，满足 OCP。
 *
 * @author elaina
 */
@Slf4j
public class ScriptDataSource implements TypedDataSource<GalleryItem> {

    /**
     * 单脚本单次返回的最大条目数（脚本返回更多时截断，防异常脚本拖垮聚合）
     */
    private static final int MAX_ITEMS_PER_SCRIPT = 50;

    /**
     * 默认降级阈值：连续失败达到 3 次本轮暂时跳过，避免每次搜索都等超时
     */
    private static final int DEFAULT_FAILURE_SKIP_THRESHOLD = 3;

    /**
     * 默认冷却时长（分钟）：冷却结束后重新尝试，成功即恢复
     */
    private static final int DEFAULT_FAILURE_SKIP_COOLDOWN_MINUTES = 10;

    private final String type;

    private final ScriptRegistry scriptRegistry;

    private final ImageProxy imageProxy;

    /**
     * 连续失败达到该次数后跳过该脚本（A4.2 源健康分降级）
     */
    private final int failureSkipThreshold;

    /**
     * 降级冷却时长（毫秒）：冷却结束后重新尝试
     */
    private final long failureSkipCooldownMillis;

    /**
     * 便捷构造（无图片代理，等价于空代理）；单测与默认装配使用
     */
    public ScriptDataSource(String type, ScriptRegistry scriptRegistry) {
        this(type, scriptRegistry, ImageProxy.IDENTITY, DEFAULT_FAILURE_SKIP_THRESHOLD,
                DEFAULT_FAILURE_SKIP_COOLDOWN_MINUTES);
    }

    /**
     * 带图片代理的构造；降级策略取默认值
     */
    public ScriptDataSource(String type, ScriptRegistry scriptRegistry, ImageProxy imageProxy) {
        this(type, scriptRegistry, imageProxy, DEFAULT_FAILURE_SKIP_THRESHOLD,
                DEFAULT_FAILURE_SKIP_COOLDOWN_MINUTES);
    }

    /**
     * 指定降级阈值的构造（冷却时长取默认值）
     */
    public ScriptDataSource(String type, ScriptRegistry scriptRegistry,
                            ImageProxy imageProxy, int failureSkipThreshold) {
        this(type, scriptRegistry, imageProxy, failureSkipThreshold, DEFAULT_FAILURE_SKIP_COOLDOWN_MINUTES);
    }

    /**
     * 完整构造：阈值与冷却时长均来自配置（nexus.search.failure-skip-*）
     */
    public ScriptDataSource(String type, ScriptRegistry scriptRegistry, ImageProxy imageProxy,
                            int failureSkipThreshold, int failureSkipCooldownMinutes) {
        this.type = type;
        this.scriptRegistry = scriptRegistry;
        this.imageProxy = imageProxy;
        this.failureSkipThreshold = Math.max(1, failureSkipThreshold);
        this.failureSkipCooldownMillis = Math.max(0, failureSkipCooldownMinutes) * 60_000L;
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
        return doSearch(searchText, pageNum, pageSize, context, null);
    }

    @Override
    public IPage<GalleryItem> doSearch(String searchText, long pageNum, long pageSize, SearchContext context,
                                       List<String> sources) {
        return doSearch(searchText, pageNum, pageSize, context, sources, null);
    }

    @Override
    public IPage<GalleryItem> doSearch(String searchText, long pageNum, long pageSize, SearchContext context,
                                       List<String> sources, SearchFilters filters) {
        // 找到声明了本类型且对当前用户可见的全部脚本（顺序 = 装载顺序，稳定）；
        // sources 非空时只保留用户勾选的脚本源
        List<ScriptDefinition> definitions = scriptRegistry.getAccessibleDefinitions(context).stream()
                .filter(def -> def.meta().getSearchType().equals(type))
                .filter(def -> sources == null || sources.isEmpty() || sources.contains(def.meta().getName()))
                // 源健康分降级：连续失败达阈值且仍在冷却期的脚本本轮跳过，冷却结束后重试
                .filter(def -> !scriptRegistry.isCoolingDown(
                        def.meta().getName(), failureSkipThreshold, failureSkipCooldownMillis))
                .toList();
        Page<GalleryItem> page = new Page<>(pageNum, pageSize);
        if (definitions.isEmpty()) {
            log.warn("script datasource has no accessible scripts, type={}, sources={}", type, sources);
            return page;
        }
        // 每脚本预算 = 本页条数在多脚本间均分：避免先注册脚本占满整页、后续脚本永远被截断掉
        int perScriptSize = (int) Math.max(1, (pageSize + definitions.size() - 1) / definitions.size());
        Map<String, Object> scriptFilters = filters == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(filters.toScriptFilters());
        scriptFilters.put("pageSize", perScriptSize);
        Map<String, Object> opts = Map.of("filters", scriptFilters);

        List<List<GalleryItem>> perScript = new ArrayList<>();
        boolean totalKnown = false;
        long knownTotal = 0L;
        for (ScriptDefinition definition : definitions) {
            try {
                Map<String, Object> result = scriptRegistry.invokeSearch(
                        definition.meta().getName(), searchText, pageNum, opts, context);
                List<GalleryItem> items = normalize(result, definition);
                perScript.add(items);
                // 脚本可回传真实分页元信息（total 条数 / totalPages 页数 / hasNext 是否有下一页）
                Long total = asLong(result.get("total"));
                Long totalPages = asLong(result.get("totalPages"));
                Boolean hasNext = asBoolean(result.get("hasNext"));
                if (total != null) {
                    knownTotal += total;
                    totalKnown = true;
                } else if (totalPages != null) {
                    knownTotal += totalPages * perScriptSize;
                    totalKnown = true;
                } else if (Boolean.FALSE.equals(hasNext)) {
                    knownTotal += (pageNum - 1) * perScriptSize + items.size();
                    totalKnown = true;
                }
            } catch (ScriptExecutionException e) {
                // 记录并继续其余脚本（AI 诊断可读失败计数）
                log.warn("script source failed, type={}, script={}, reason={}",
                        type, definition.meta().getName(), e.getMessage());
            }
        }
        List<GalleryItem> merged = interleave(perScript);
        long recordCount = Math.min(merged.size(), pageSize);
        if (recordCount > 0) {
            page.setRecords(new ArrayList<>(merged.subList(0, (int) recordCount)));
        }
        if (totalKnown) {
            // 脚本源给出了真实总数：直接用（合并多脚本时累加），分页器可显示准确页数
            page.setTotal(Math.max(knownTotal, recordCount));
        } else {
            // 渐进式总数：拿不到真实总数时，当前页之前确切数 + 当前页 + 取满一页时预支下一页
            boolean hasMore = (long) merged.size() >= pageSize;
            page.setTotal((pageNum - 1) * pageSize + recordCount + (hasMore ? pageSize : 0));
        }
        return page;
    }

    /**
     * 多脚本结果轮转交叉合并：第 0 轮取各脚本首条、第 1 轮取各脚本次条……
 * 相比简单拼接，保证每个脚本都能公平进入本页（否则先注册脚本会占满整页）。
     */
    private List<GalleryItem> interleave(List<List<GalleryItem>> perScript) {
        int max = 0;
        for (List<GalleryItem> list : perScript) {
            max = Math.max(max, list.size());
        }
        List<GalleryItem> merged = new ArrayList<>();
        for (int i = 0; i < max; i++) {
            for (List<GalleryItem> list : perScript) {
                if (i < list.size()) {
                    merged.add(list.get(i));
                }
            }
        }
        return merged;
    }

    @Override
    public List<SourceOption> listSources(SearchContext context) {
        return scriptRegistry.getAccessibleDefinitions(context).stream()
                .filter(def -> def.meta().getSearchType().equals(type))
                .map(def -> new SourceOption(def.meta().getName(),
                        def.meta().getDisplayName() == null || def.meta().getDisplayName().isBlank()
                                ? def.meta().getName() : def.meta().getDisplayName()))
                .toList();
    }

    /**
     * 脚本返回结构 → GalleryItem 列表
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
            // 脚本输出属于不可信内容：所有可点击地址只接受 http/https，
            // 防止 javascript:/data: 混进前端 href 或 window.open
            // AI 生成脚本常用 detailUrl/coverUrl 字段名（与脚本开发提示词契约一致），此处做别名兼容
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
                    .sourceName(definition.meta().getDisplayName())
                    .sourceUrl(sourceUrl == null || sourceUrl.isBlank() ? url : sourceUrl)
                    .build();
            // 展示地址（A4.1 §9.8）：脚本级 imageProxy 开关代理全部返回图片；
            // imageProxyHosts 为按主机的细粒度声明，两者都未配置时不代理
            String imageUrl = thumbUrl == null || thumbUrl.isBlank() ? url : thumbUrl;
            ScriptMeta meta = definition.meta();
            List<String> proxyHosts = meta.getImageProxyHosts();
            if (Boolean.TRUE.equals(meta.getImageProxy())) {
                String refererHost = refererHostOf(sourceUrl, url, galleryUrl);
                String displayUrl = imageProxy.toDisplayUrl(imageUrl, refererHost);
                if (displayUrl != null && !displayUrl.equals(imageUrl)) {
                    galleryItem.setDisplayUrl(displayUrl);
                }
            } else if (proxyHosts != null && !proxyHosts.isEmpty()
                    && imageProxy.supports(imageUrl, proxyHosts)) {
                galleryItem.setDisplayUrl(imageProxy.toDisplayUrl(imageUrl, proxyHosts));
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
     * 只保留合法的 http/https 地址；其余（javascript:/data:/相对路径）返回 null
     */
    private String safeUrl(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return UrlNormalizer.isHttpUrl(value) ? value : null;
    }

    /**
     * 脚本级图片代理的 Referer 注入主机：取条目来源页（详情页）主机，
     * 详情页与 Referer 校验站点通常同域；全部取不到返回 null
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
                // 非法地址直接跳过，取下一个候选
            }
        }
        return null;
    }

    /**
     * 依次取字段列表中第一个能通过 safeUrl 校验的值（AI 脚本字段名别名兼容）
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

    private Long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private Boolean asBoolean(Object value) {
        if (value instanceof Boolean b) {
            return b;
        }
        if (value instanceof String s) {
            return "true".equalsIgnoreCase(s.trim());
        }
        return null;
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
