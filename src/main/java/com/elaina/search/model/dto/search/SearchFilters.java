package com.elaina.search.model.dto.search;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.elaina.search.utils.text.JsonUtils;

import lombok.Data;

/**
 * 统一筛选条件，前端只提交非空维度，脚本源按 meta.filters 选择性使用。
 *
 * @author elaina
 */
@Data
public class SearchFilters implements Serializable {

    private static final long serialVersionUID = 1L;

    private List<String> tagsInclude;

    private List<String> tagsExclude;

    private String rating;

    private Integer minWidth;

    private Integer minHeight;

    private String mediaType;

    private String author;

    private String dateFrom;

    private String dateTo;

    private String sort;

    public boolean hasAny() {
        return !normalizedTags(tagsInclude).isEmpty()
                || !normalizedTags(tagsExclude).isEmpty()
                || notBlank(rating) || minWidth != null || minHeight != null
                || notBlank(mediaType) || notBlank(author)
                || notBlank(dateFrom) || notBlank(dateTo) || notBlank(sort);
    }

    public Map<String, Object> toScriptFilters() {
        Map<String, Object> filters = new LinkedHashMap<>();
        List<String> include = normalizedTags(tagsInclude);
        if (!include.isEmpty()) {
            filters.put("tagsInclude", include);
        }
        List<String> exclude = normalizedTags(tagsExclude);
        if (!exclude.isEmpty()) {
            filters.put("tagsExclude", exclude);
        }
        putIfNotBlank(filters, "rating", rating);
        if (minWidth != null && minWidth > 0) {
            filters.put("minWidth", minWidth);
        }
        if (minHeight != null && minHeight > 0) {
            filters.put("minHeight", minHeight);
        }
        putIfNotBlank(filters, "mediaType", mediaType);
        putIfNotBlank(filters, "author", author);
        putIfNotBlank(filters, "dateFrom", dateFrom);
        putIfNotBlank(filters, "dateTo", dateTo);
        putIfNotBlank(filters, "sort", sort);
        return filters;
    }

    public String canonical() {
        if (!hasAny()) {
            return "";
        }
        Map<String, Object> normalized = new LinkedHashMap<>(toScriptFilters());
        if (normalized.get("tagsInclude") instanceof List<?> include) {
            normalized.put("tagsInclude", include.stream().map(String::valueOf).sorted().toList());
        }
        if (normalized.get("tagsExclude") instanceof List<?> exclude) {
            normalized.put("tagsExclude", exclude.stream().map(String::valueOf).sorted().toList());
        }
        return JsonUtils.toJson(normalized);
    }

    private List<String> normalizedTags(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return List.of();
        }
        List<String> normalized = new ArrayList<>();
        for (String tag : tags) {
            if (notBlank(tag)) {
                normalized.add(tag.trim());
            }
        }
        return normalized.stream().distinct().toList();
    }

    private void putIfNotBlank(Map<String, Object> target, String key, String value) {
        if (notBlank(value)) {
            target.put(key, value.trim());
        }
    }

    private boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
