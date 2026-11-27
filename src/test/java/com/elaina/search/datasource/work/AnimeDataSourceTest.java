package com.elaina.search.datasource.work;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.model.WorkItem;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.dto.search.SearchFilters;
import com.elaina.search.model.vo.animeVO.AnimeMetaVO;
import com.elaina.search.script.engine.GalleryScriptEngine;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.store.FileScriptStore;
import com.elaina.search.service.work.AnimeMetadataService;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 番剧数据源行为基线：Bangumi 为准、来源页按标题补充可播单元。
 *
 * @author elaina
 */
class AnimeDataSourceTest {

    @TempDir
    Path tempDir;

    private AnimeMetaVO meta() {
        return AnimeMetaVO.builder()
                .bangumiId(123L)
                .name("JP Name")
                .nameCn("中文名")
                .summary("简介")
                .coverUrl("https://bgm.example/cover.jpg")
                .score(8.5)
                .rank(10)
                .tags(List.of("tag"))
                .airDate("2020-04-01")
                .totalEpisodes(12)
                .build();
    }

    @Test
    @DisplayName("搜索以 Bangumi 条目为准并映射统一作品字段")
    void should_map_bangumi_meta_to_work_item() {
        AnimeMetadataService service = mock(AnimeMetadataService.class);
        when(service.search("x", 2, 5))
                .thenReturn(new AnimeMetadataService.SearchPage(List.of(meta()), 42));
        AnimeDataSource dataSource = new AnimeDataSource(service, mock(WorkDataSource.class));

        IPage<WorkItem> page = dataSource.doSearch("x", 2, 5);

        assertEquals(42, page.getTotal());
        assertEquals(1, page.getRecords().size());
        WorkItem item = page.getRecords().get(0);
        assertEquals("anime", item.getContentType());
        assertEquals("中文名", item.getTitle());
        assertEquals("JP Name", item.getOriginalTitle());
        assertEquals("https://bgm.tv/subject/123", item.getDetailUrl());
        assertEquals("https://bgm.tv/subject/123", item.getSourceUrl());
        assertEquals("Bangumi", item.getSourceName());
        assertEquals(2020, item.getYear());
        assertEquals(12L, item.getTotalUnits());
        assertEquals(123L, item.getAttributes().get("bangumiId"));
        assertEquals(8.5, item.getAttributes().get("score"));
        assertEquals(10, item.getAttributes().get("rank"));
    }

    @Test
    @DisplayName("番剧标签筛选走 Bangumi filter.tag，不当关键字搜索")
    void should_search_by_tag_for_bangumi() {
        AnimeMetadataService service = mock(AnimeMetadataService.class);
        when(service.searchByTag(List.of("萝莉"), 1, 10))
                .thenReturn(new AnimeMetadataService.SearchPage(List.of(meta()), 1));
        AnimeDataSource dataSource = new AnimeDataSource(service, mock(WorkDataSource.class));
        SearchFilters filters = new SearchFilters();
        filters.setTagsInclude(List.of("萝莉"));

        IPage<WorkItem> page = dataSource.doSearch("", 1, 10, SearchContext.empty(),
                List.of("age"), filters);

        assertEquals(1, page.getRecords().size());
        verify(service).searchByTag(List.of("萝莉"), 1, 10);
        verify(service, never()).search("", 1, 10);
    }

    @Test
    @DisplayName("searchSourcePage 按标题委托作品脚本源")
    void should_delegate_source_page_to_work_datasource() throws Exception {
        ScriptProperties properties = new ScriptProperties();
        properties.setExternalDir(tempDir.toString());
        Files.writeString(tempDir.resolve("age.js"), """
                /* atsume-script
                {"name":"age","searchType":"anime","displayName":"AGE","allowedHosts":["example.com"]}
                */
                function search(k, p, o) {
                  return { items: [ { title: '番剧A', detailUrl: 'https://example.com/age/1',
                    totalUnits: 12 } ] };
                }
                """, StandardCharsets.UTF_8);
        ScriptRegistry registry = new ScriptRegistry(new GalleryScriptEngine(properties),
                List.of(new FileScriptStore(properties)), null);
        registry.load();
        WorkDataSource sources = new WorkDataSource("anime", registry, 3, 10);
        AnimeDataSource dataSource = new AnimeDataSource(mock(AnimeMetadataService.class), sources);

        IPage<WorkItem> page = dataSource.searchSourcePage("番剧A", 1, 5, SearchContext.empty());

        assertEquals(1, page.getRecords().size());
        assertEquals("age", page.getRecords().get(0).getSources().get(0).getScriptName());
    }
}
