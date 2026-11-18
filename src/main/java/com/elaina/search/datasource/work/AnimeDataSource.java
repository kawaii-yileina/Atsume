package com.elaina.search.datasource.work;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.datasource.SourceOption;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.WorkItem;
import com.elaina.search.model.vo.animeVO.AnimeMetaVO;
import com.elaina.search.service.work.AnimeMetadataService;

import lombok.extern.slf4j.Slf4j;

/**
 * 番剧搜索数据源。
 *
 * 条目、标题、封面、简介和分页以 Bangumi 为准；脚本源只负责补充可播放线路。
 * 没有线路的 Bangumi 条目仍然保留，详情页只提示暂无可用播放源。
 *
 * @author elaina
 */
@Slf4j
public class AnimeDataSource implements TypedDataSource<WorkItem> {

    private final AnimeMetadataService metadataService;

    private final WorkDataSource sourceDataSource;

    public AnimeDataSource(AnimeMetadataService metadataService, WorkDataSource sourceDataSource) {
        this.metadataService = metadataService;
        this.sourceDataSource = sourceDataSource;
    }

    @Override
    public String getType() {
        return SearchTypeEnum.ANIME.getValue();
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
        AnimeMetadataService.SearchPage bangumi = metadataService.search(
                searchText, pageNum, pageSize);
        List<WorkItem> records = new ArrayList<>();
        for (AnimeMetaVO meta : bangumi.items()) {
            records.add(toWorkItem(meta));
        }
        Page<WorkItem> page = new Page<>(pageNum, pageSize, bangumi.total());
        page.setRecords(records);
        return page;
    }

    /**
     * 仅在详情页需要播放源时调用，搜索结果本身不触发任何脚本源查询。
     */
    public IPage<WorkItem> searchSourcePage(String title, long pageNum, long pageSize,
                                            SearchContext context) {
        return sourceDataSource.doSearch(title, pageNum, pageSize, context, null);
    }

    @Override
    public List<SourceOption> listSources(SearchContext context) {
        return sourceDataSource.listSources(context);
    }

    private WorkItem toWorkItem(AnimeMetaVO meta) {
        String bangumiUrl = "https://bgm.tv/subject/" + meta.getBangumiId();
        String title = firstNonBlank(meta.getNameCn(), meta.getName());
        Map<String, Object> attributes = new LinkedHashMap<>();
        attributes.put("bangumiId", meta.getBangumiId());
        attributes.put("score", meta.getScore());
        attributes.put("rank", meta.getRank());
        attributes.put("originalName", meta.getName());
        return WorkItem.builder()
                .contentType(SearchTypeEnum.ANIME.getValue())
                .title(title)
                .originalTitle(meta.getName())
                .coverUrl(meta.getCoverUrl())
                .description(meta.getSummary())
                .tags(meta.getTags())
                .year(yearOf(meta.getAirDate()))
                .totalUnits(meta.getTotalEpisodes() == null ? null : meta.getTotalEpisodes().longValue())
                .sourceName("Bangumi")
                .sourceUrl(bangumiUrl)
                .detailUrl(bangumiUrl)
                .attributes(attributes)
                .build();
    }

    private Integer yearOf(String date) {
        if (date == null || date.length() < 4) {
            return null;
        }
        try {
            return Integer.parseInt(date.substring(0, 4));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String firstNonBlank(String first, String second) {
        return first != null && !first.isBlank() ? first : second;
    }
}
