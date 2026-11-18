package com.elaina.search.datasource.work;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.elaina.search.datasource.AbstractScriptDataSource;
import com.elaina.search.model.WorkItem;
import com.elaina.search.model.WorkSource;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.utils.http.NetUtils;
import com.elaina.search.utils.text.UrlNormalizer;

/**
 * 作品数据源：小说、漫画、番剧、连续剧共用同一套脚本执行与分页逻辑，
 * 只是检索类型不同。编排复用 AbstractScriptDataSource，这里负责作品字段归一与跨来源合并。
 *
 * @author elaina
 */
public class WorkDataSource extends AbstractScriptDataSource<WorkItem> {

    /**
     * 总数上限，避免异常脚本导致前端分页计算出超大页数。
     */
    private static final long MAX_TOTAL = 10_000L;

    public WorkDataSource(String type, ScriptRegistry scriptRegistry,
                          int failureSkipThreshold, int failureSkipCooldownMinutes) {
        super(type, scriptRegistry, failureSkipThreshold, failureSkipCooldownMinutes, MAX_TOTAL);
    }

    @Override
    protected List<WorkItem> afterMerge(List<WorkItem> merged) {
        return groupWorks(merged);
    }

    @Override
    protected List<WorkItem> normalize(Map<String, Object> result, ScriptDefinition definition) {
        List<WorkItem> items = new ArrayList<>();
        Object rawItems = result == null ? null : result.get("items");
        if (!(rawItems instanceof List<?> list)) {
            return items;
        }
        String sourceName = displayNameOf(definition);
        for (Object raw : list) {
            if (!(raw instanceof Map<?, ?> map)) {
                continue;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> item = (Map<String, Object>) map;
            String title = asString(item.get("title"));
            String detailUrl = safeUrl(firstNonBlank(asString(item.get("detailUrl")),
                    asString(item.get("url")), asString(item.get("sourceUrl"))));
            if (title == null || title.isBlank() || detailUrl == null
                    || !hostAllowed(detailUrl, definition)) {
                continue;
            }
            String contentType = asString(item.get("contentType"));
            if (contentType == null || contentType.isBlank()) {
                contentType = getType().toUpperCase(Locale.ROOT);
            }
            String sourceUrl = safeUrl(asString(item.get("sourceUrl")));
            String latestUnit = asString(item.get("latestUnit"));
            Long totalUnits = asLong(item.get("totalUnits"));
            String updatedAt = asString(item.get("updatedAt"));
            Object rawAttributes = item.get("attributes");
            Map<String, Object> attributes = toAttributes(rawAttributes);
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

    /**
     * 同一作品在多个脚本来源出现时合并来源列表，并补齐缺失字段。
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

    @SuppressWarnings("unchecked")
    private Map<String, Object> toAttributes(Object rawAttributes) {
        return rawAttributes instanceof Map
                ? new LinkedHashMap<>((Map<String, Object>) rawAttributes) : Map.of();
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
