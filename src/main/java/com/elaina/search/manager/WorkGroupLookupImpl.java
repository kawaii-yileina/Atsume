package com.elaina.search.manager;

import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.cache.WorkDetailCache;
import com.elaina.search.datasource.DataSourceRegistry;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.datasource.work.AnimeDataSource;
import com.elaina.search.model.WorkItem;
import com.elaina.search.model.context.SearchContext;

import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class WorkGroupLookupImpl implements WorkGroupLookup {

    private final DataSourceRegistry dataSourceRegistry;

    private final WorkDetailCache detailCache;

    @Override
    @SuppressWarnings("unchecked")
    public WorkItem find(String title, String type, String workUrl, SearchContext context) {
        if (StringUtils.isAnyBlank(title, type)) {
            return null;
        }
        WorkItem cached = detailCache.getSourceGroup(type, title, context);
        if (cached != null) {
            return cached;
        }
        TypedDataSource<?> dataSource = dataSourceRegistry.getDataSourceByType(type);
        if (dataSource == null) {
            return null;
        }
        IPage<?> page;
        if (dataSource instanceof AnimeDataSource animeDataSource) {
            page = animeDataSource.searchSourcePage(title, 1, 10, context);
        } else {
            page = ((TypedDataSource<WorkItem>) dataSource).doSearch(title, 1, 10, context);
        }
        if (page.getRecords() == null) {
            return null;
        }
        String normalized = normalizeTitle(title);
        WorkItem best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (Object raw : page.getRecords()) {
            if (!(raw instanceof WorkItem item)) {
                continue;
            }
            if (containsSource(item, workUrl)) {
                detailCache.putSourceGroup(type, title, context, item);
                return item;
            }
            String itemTitle = normalizeTitle(item.getTitle());
            if (itemTitle.isEmpty()) {
                continue;
            }
            // 标题归一化后双向前缀匹配：源站常带季度/后缀（如"X 全国大会篇"），
            // 精确匹配过于脆弱导致播放线路常年为空；短侧 ≥4 防止误匹配
            boolean matched = itemTitle.equals(normalized)
                    || (normalized.length() >= 4 && itemTitle.startsWith(normalized))
                    || (itemTitle.length() >= 4 && normalized.startsWith(itemTitle));
            if (matched) {
                int distance = Math.abs(itemTitle.length() - normalized.length());
                if (distance < bestDistance) {
                    best = item;
                    bestDistance = distance;
                }
            }
        }
        if (best != null) {
            detailCache.putSourceGroup(type, title, context, best);
            return best;
        }
        detailCache.putSourceGroup(type, title, context, WorkItem.builder()
                .contentType(type)
                .title(title)
                .sources(List.of())
                .build());
        return null;
    }

    private boolean containsSource(WorkItem item, String workUrl) {
        if (workUrl == null || item.getSources() == null) {
            return false;
        }
        return item.getSources().stream().anyMatch(source -> source.getDetailUrl() != null
                && source.getDetailUrl().equals(workUrl));
    }

    private String normalizeTitle(String title) {
        if (title == null) {
            return "";
        }
        return title.toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}]+", "");
    }
}
