package com.elaina.search.datasource.work;
import com.elaina.search.model.GalleryItem;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.datasource.SourceOption;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.dto.search.SearchFilters;
import com.elaina.search.model.WorkItem;
import com.elaina.search.model.WorkSource;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.error.ScriptExecutionException;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.utils.http.NetUtils;
import com.elaina.search.utils.text.UrlNormalizer;

import lombok.extern.slf4j.Slf4j;

/**
 * 连续内容脚本数据源。
 *
 * 小说、漫画、番剧、连续剧共用同一套执行与分页逻辑，仅在各自 searchType 下运行脚本，
 * 返回 WorkItem 而不是图片专用的 GalleryItem。
 *
 * @author elaina
 */
@Slf4j
public class WorkDataSource implements TypedDataSource<WorkItem> {

    private static final int MAX_ITEMS_PER_SCRIPT = 50;

    private static final long MAX_TOTAL = 10_000L;

    private final String type;

    private final ScriptRegistry scriptRegistry;

    private final int failureSkipThreshold;

    private final long failureSkipCooldownMillis;

    public WorkDataSource(String type, ScriptRegistry scriptRegistry,
                          int failureSkipThreshold, int failureSkipCooldownMinutes) {
        this.type = type;
        this.scriptRegistry = scriptRegistry;
        this.failureSkipThreshold = Math.max(1, failureSkipThreshold);
        this.failureSkipCooldownMillis = Math.max(0, failureSkipCooldownMinutes) * 60_000L;
    }

    @Override
    public String getType() {
        return type;
    }

    @Override
    public IPage<WorkItem> doSearch(String searchText, long pageNum, long pageSize) {
        return doSearch(searchText, pageNum, pageSize, SearchContext.anonymous());
    }

    @Override
    public IPage<WorkItem> doSearch(String searchText, long pageNum, long pageSize,
                                     SearchContext context) {
        return doSearch(searchText, pageNum, pageSize, context, null);
    }

    @Override
    public IPage<WorkItem> doSearch(String searchText, long pageNum, long pageSize,
                                     SearchContext context, List<String> sources) {
        return doSearch(searchText, pageNum, pageSize, context, sources, null);
    }

    @Override
    public IPage<WorkItem> doSearch(String searchText, long pageNum, long pageSize,
                                     SearchContext context, List<String> sources, SearchFilters filters) {
        List<ScriptDefinition> definitions = scriptRegistry.getAccessibleDefinitions(context).stream()
                .filter(def -> def.meta().getSearchType().equals(type))
                .filter(def -> sources == null || sources.isEmpty()
                        || sources.contains(def.meta().getName()))
                .filter(def -> !scriptRegistry.isCoolingDown(def.meta().getName(),
                        failureSkipThreshold, failureSkipCooldownMillis))
                .toList();
        Page<WorkItem> page = new Page<>(pageNum, pageSize);
        if (definitions.isEmpty()) {
            log.warn("work datasource has no accessible scripts, type={}, sources={}", type, sources);
            return page;
        }

        int perScriptSize = (int) Math.max(1, (pageSize + definitions.size() - 1) / definitions.size());
        Map<String, Object> scriptFilters = filters == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(filters.toScriptFilters());
        scriptFilters.put("pageSize", perScriptSize);
        Map<String, Object> opts = Map.of("filters", scriptFilters);
        List<List<WorkItem>> perScript = new ArrayList<>();
        boolean totalKnown = false;
        long knownTotal = 0L;
        for (ScriptDefinition definition : definitions) {
            try {
                Map<String, Object> result = scriptRegistry.invokeSearch(
                        definition.meta().getName(), searchText, pageNum, opts, context);
                List<WorkItem> items = normalize(result, definition);
                perScript.add(items);
                Long total = asLong(result == null ? null : result.get("total"));
                Long totalPages = asLong(result == null ? null : result.get("totalPages"));
                Boolean hasNext = asBoolean(result == null ? null : result.get("hasNext"));
                if (total != null) {
                    knownTotal = Math.min(MAX_TOTAL, knownTotal + Math.max(0L, total));
                    totalKnown = true;
                } else if (totalPages != null) {
                    long pages = Math.min(MAX_TOTAL, Math.max(0L, totalPages));
                    knownTotal = Math.min(MAX_TOTAL, knownTotal + pages * perScriptSize);
                    totalKnown = true;
                } else if (Boolean.FALSE.equals(hasNext)) {
                    knownTotal = Math.min(MAX_TOTAL,
                            knownTotal + (pageNum - 1) * perScriptSize + items.size());
                    totalKnown = true;
                }
            } catch (ScriptExecutionException e) {
                log.warn("work script failed, type={}, script={}, reason={}",
                        type, definition.meta().getName(), e.getMessage());
            }
        }

        List<WorkItem> merged = groupWorks(interleave(perScript));
        long recordCount = Math.min(merged.size(), pageSize);
        if (recordCount > 0) {
            page.setRecords(new ArrayList<>(merged.subList(0, (int) recordCount)));
        }
        if (totalKnown) {
            page.setTotal(Math.max(knownTotal, recordCount));
        } else {
            boolean hasMore = (long) merged.size() >= pageSize;
            page.setTotal((pageNum - 1) * pageSize + recordCount + (hasMore ? pageSize : 0));
        }
        return page;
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
     * 同一作品在多个脚本源出现时按标题归并，来源放入 sources，避免搜索结果重复。
     */
    private List<WorkItem> groupWorks(List<WorkItem> items) {
        Map<String, WorkItem> grouped = new LinkedHashMap<>();
        for (WorkItem item : items) {
            String key = item.getContentType() + "|" + normalizeTitle(item.getTitle());
            WorkItem existing = grouped.get(key);
            if (existing == null) {
                grouped.put(key, item);
            } else {
                mergeWork(existing, item);
            }
        }
        return new ArrayList<>(grouped.values());
    }

    private void mergeWork(WorkItem target, WorkItem extra) {
        List<WorkSource> sources = new ArrayList<>(target.getSources() == null
                ? List.of() : target.getSources());
        if (extra.getSources() != null) {
            sources.addAll(extra.getSources());
        }
        Map<String, WorkSource> unique = new LinkedHashMap<>();
        for (WorkSource source : sources) {
            if (source != null && source.getDetailUrl() != null) {
                unique.putIfAbsent(source.getDetailUrl(), source);
            }
        }
        target.setSources(new ArrayList<>(unique.values()));
        if (target.getLatestUnit() == null && extra.getLatestUnit() != null) {
            target.setLatestUnit(extra.getLatestUnit());
        }
        if (extra.getTotalUnits() != null
                && (target.getTotalUnits() == null || extra.getTotalUnits() > target.getTotalUnits())) {
            target.setTotalUnits(extra.getTotalUnits());
        }
        if (target.getCoverUrl() == null && extra.getCoverUrl() != null) {
            target.setCoverUrl(extra.getCoverUrl());
        }
        if (target.getDescription() == null && extra.getDescription() != null) {
            target.setDescription(extra.getDescription());
        }
    }

    private String normalizeTitle(String title) {
        if (title == null) {
            return "";
        }
        return title.toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}，。！？、：；（）【】《》·]+", "");
    }

    private List<WorkItem> interleave(List<List<WorkItem>> perScript) {
        int max = 0;
        for (List<WorkItem> list : perScript) {
            max = Math.max(max, list.size());
        }
        List<WorkItem> merged = new ArrayList<>();
        for (int i = 0; i < max; i++) {
            for (List<WorkItem> list : perScript) {
                if (i < list.size()) {
                    merged.add(list.get(i));
                }
            }
        }
        return merged;
    }

    @SuppressWarnings("unchecked")
    private List<WorkItem> normalize(Map<String, Object> result, ScriptDefinition definition) {
        List<WorkItem> items = new ArrayList<>();
        Object rawItems = result == null ? null : result.get("items");
        if (!(rawItems instanceof List<?> list)) {
            return items;
        }
        String sourceName = definition.meta().getDisplayName() == null
                || definition.meta().getDisplayName().isBlank()
                ? definition.meta().getName() : definition.meta().getDisplayName();
        for (Object raw : list) {
            if (items.size() >= MAX_ITEMS_PER_SCRIPT) {
                break;
            }
            if (!(raw instanceof Map)) {
                continue;
            }
            Map<String, Object> item = (Map<String, Object>) raw;
            String title = asString(item.get("title"));
            String detailUrl = safeUrl(firstNonBlank(asString(item.get("detailUrl")),
                    asString(item.get("url")), asString(item.get("sourceUrl"))));
            if (title == null || title.isBlank() || detailUrl == null
                    || !hostAllowed(detailUrl, definition)) {
                continue;
            }
            String contentType = asString(item.get("contentType"));
            if (contentType == null || contentType.isBlank()) {
                contentType = type.toUpperCase(Locale.ROOT);
            }
            String sourceUrl = safeUrl(asString(item.get("sourceUrl")));
            String latestUnit = asString(item.get("latestUnit"));
            Long totalUnits = asLong(item.get("totalUnits"));
            String updatedAt = asString(item.get("updatedAt"));
            Object rawAttributes = item.get("attributes");
            Map<String, Object> attributes = rawAttributes instanceof Map
                    ? new LinkedHashMap<>((Map<String, Object>) rawAttributes) : Map.of();
            items.add(WorkItem.builder()
                    .contentType(contentType.toLowerCase(Locale.ROOT))
                    .title(title)
                    .originalTitle(asString(item.get("originalTitle")))
                    .coverUrl(safeUrl(firstNonBlank(asString(item.get("coverUrl")),
                            asString(item.get("thumbUrl")), asString(item.get("cover")))))
                    .description(firstNonBlank(asString(item.get("description")),
                            asString(item.get("summary")), asString(item.get("synopsis"))))
                    .author(asString(item.get("author")))
                    .artist(asString(item.get("artist")))
                    .tags(asStringList(item.get("tags")))
                    .status(asString(item.get("status")))
                    .year(asInt(item.get("year")))
                    .region(asString(item.get("region")))
                    .language(asString(item.get("language")))
                    .totalUnits(totalUnits)
                    .latestUnit(latestUnit)
                    .updatedAt(updatedAt)
                    .sourceName(sourceName)
                    .sourceUrl(sourceUrl == null ? detailUrl : sourceUrl)
                    .detailUrl(detailUrl)
                    .sources(List.of(WorkSource.builder()
                            .sourceName(sourceName)
                            .scriptName(definition.meta().getName())
                            .sourceUrl(sourceUrl == null ? detailUrl : sourceUrl)
                            .detailUrl(detailUrl)
                            .latestUnit(latestUnit)
                            .totalUnits(totalUnits)
                            .updatedAt(updatedAt)
                            .build()))
                    .attributes(attributes)
                    .build());
        }
        return items;
    }

    private boolean hostAllowed(String url, ScriptDefinition definition) {
        List<String> hosts = definition.meta().getAllowedHosts();
        if (hosts == null || hosts.isEmpty()) {
            return false;
        }
        try {
            String host = URI.create(url).getHost();
            return NetUtils.hostAllowed(host, hosts);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private String asString(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() || "null".equals(text) ? null : text;
    }

    private String safeUrl(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return UrlNormalizer.isHttpUrl(value) ? value : null;
    }

    private Integer asInt(Object value) {
        Long number = asLong(value);
        return number == null ? null : number.intValue();
    }

    private Long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private Boolean asBoolean(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text) {
            return "true".equalsIgnoreCase(text.trim());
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
