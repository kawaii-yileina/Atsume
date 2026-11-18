package com.elaina.search.quality.sanitize;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.model.WorkItem;
import com.elaina.search.quality.sanitize.SearchResultSanitizer;
import com.elaina.search.quality.health.QualityStats;
import com.elaina.search.utils.text.UrlNormalizer;

import org.springframework.stereotype.Component;

/**
 * 小说、漫画、番剧、连续剧结果清洗：URL 安全校验与详情地址去重。
 *
 * @author elaina
 */
@Component
public class WorkResultSanitizer implements SearchResultSanitizer<WorkItem> {

    @Override
    public List<String> getTypes() {
        return List.of(SearchTypeEnum.NOVEL.getValue(), SearchTypeEnum.COMIC.getValue(),
                SearchTypeEnum.ANIME.getValue(), SearchTypeEnum.DRAMA.getValue());
    }

    @Override
    public List<WorkItem> sanitize(List<WorkItem> items, QualityStats stats) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<WorkItem> unique = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (WorkItem item : items) {
            if (item == null) {
                continue;
            }
            item.setCoverUrl(safeUrl(item.getCoverUrl()));
            item.setSourceUrl(safeUrl(item.getSourceUrl()));
            String key = UrlNormalizer.normalize(item.getDetailUrl());
            if (key.isEmpty()) {
                stats.addDeadLink(1);
                continue;
            }
            if (!seen.add(key)) {
                stats.incrementDuplicate();
                continue;
            }
            unique.add(item);
        }
        return unique;
    }

    private String safeUrl(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return UrlNormalizer.isHttpUrl(value) ? value : null;
    }
}

