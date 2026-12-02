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
    public WorkItem find(String title, String type, String workUrl, SearchContext context) {
        if (StringUtils.isAnyBlank(title, type)) {
            return null;
        }
        WorkItem grouped = detailCache.getOrLoadSourceGroup(type, title, context,
                () -> lookup(title, type, workUrl, context));
        // 空 sources 是“查过但没有匹配”的缓存标记，统一归一化为 null；
        // 否则首次调用返回 null、后续调用返回空工作项，同一查询的语义会发生变化。
        if (grouped == null || grouped.getSources() == null || grouped.getSources().isEmpty()) {
            return null;
        }
        return grouped;
    }

    /**
     * 回源检索单个来源。
     *
     * 返回带空 sources 的工作项表示“查过但没有匹配”，用于缓存负结果；
     * 数据源尚未注册时返回 null，不写缓存，等脚本加载后再重试。
     */
    @SuppressWarnings("unchecked")
    private WorkItem lookup(String title, String type, String workUrl, SearchContext context) {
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
        // 结果集为空属于异常返回，不写负缓存，避免把一次抖动固定成“找不到”；
        // 真正查询成功但没有匹配时，下方返回 notFound 标记用于缓存负结果。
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
                return item;
            }
            String itemTitle = normalizeTitle(item.getTitle());
            if (itemTitle.isEmpty()) {
                continue;
            }
            // 标题归一化后双向前缀匹配：源站常带季度后缀（如“X 全国大会篇”），
            // 精确匹配过于脆弱导致播放线路常年为空；标题过短时不做前缀匹配，防止误匹配。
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
        return best != null ? best : notFound(type, title);
    }

    private WorkItem notFound(String type, String title) {
        return WorkItem.builder()
                .contentType(type)
                .title(title)
                .sources(List.of())
                .build();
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
