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
            // 详情页地址的取值优先级：detailUrl 为标准字段，url 为兼容旧脚本的备用字段，
            // sourceUrl 是兜底。取到后既要做协议校验，也要命中脚本声明的 allowedHosts，
            // 不在白名单里的条目直接丢弃，避免脚本把用户引到未授权站点。
            String detailUrl = safeUrl(firstNonBlank(asString(item.get("detailUrl")),
                    asString(item.get("url")), asString(item.get("sourceUrl"))));
            if (title == null || title.isBlank() || detailUrl == null
                    || !hostAllowed(detailUrl, definition)) {
                continue;
            }
            // 脚本没声明 contentType 时用数据源类型补齐，保证后续按类型分组时不会出现空键。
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
                            .title(title)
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
     *
     * 归并键用 contentType 加清洗后的标题：不同来源对同一作品的书名常有空格、书名号、
     * 标点差异，normalizeTitle 去掉这些噪声后再比；带上 contentType 是为了避免
     * 同名的小说和漫画被误合成一条。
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
        // 来源去重键用详情页地址：同一脚本内同一作品的详情页唯一，
        // 而来源名在跨脚本时可能重名，用名字去重会误删真正不同的来源。
        Map<String, WorkSource> unique = new LinkedHashMap<>();
        for (WorkSource source : sources) {
            if (source != null && source.getDetailUrl() != null) {
                unique.putIfAbsent(source.getDetailUrl(), source);
            }
        }
        target.setSources(new ArrayList<>(unique.values()));
        // 字段补齐遵循“先到先得、缺失才补”：
        // 最新章节取第一个非空的，总单元数取更大的（更完整），封面和简介只在目标为空时补，
        // 这样首个来源已提供的展示信息不会被后续来源覆盖。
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
        // 正则分三段理解：
        // \s 匹配空格、制表、换行等空白；
        // \p{Punct} 是 ASCII 标点（英文句点、连字符、冒号等）；
        // 后面紧跟的中文标点逐个列出（，。！？、：；（）【】《》·），覆盖书名号、间隔号等。
        // 连续命中这些字符一并删掉，只保留字母、数字和汉字，作为跨来源比较的标题键。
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
