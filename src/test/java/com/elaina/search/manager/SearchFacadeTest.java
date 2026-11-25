package com.elaina.search.manager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.Executors;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.config.search.SearchProperties;
import com.elaina.search.datasource.DataSourceRegistry;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.datasource.web.WebSearchDataSource;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.dto.search.SearchFilters;
import com.elaina.search.model.dto.search.SearchRequest;
import com.elaina.search.model.vo.search.SearchVO;
import com.elaina.search.quality.SearchResultSanitizerRegistry;
import com.elaina.search.quality.health.SourceHealthService;
import com.elaina.search.quality.health.SourceHealthTracker;
import com.elaina.search.script.model.ScriptRegistry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 搜索门面单元测试：聚合、单源降级和参数校验。
 *
 * @author elaina
 */
class SearchFacadeTest {

    private DataSourceRegistry dataSourceRegistry;

    private WebSearchDataSource webSearchDataSource;

    private TypedDataSource pictureDataSource;

    private SearchFacade searchFacade;

    @BeforeEach
    void setUp() {
        dataSourceRegistry = mock(DataSourceRegistry.class);
        webSearchDataSource = mock(WebSearchDataSource.class);
        pictureDataSource = mock(TypedDataSource.class);

        SearchProperties searchProperties = new SearchProperties();
        SearchResultProcessor searchResultProcessor =
                new SearchResultProcessor(new SearchResultSanitizerRegistry(List.of()));
        ScriptRegistry scriptRegistry = mock(ScriptRegistry.class);
        when(scriptRegistry.getDefinitions()).thenReturn(List.of());
        SourceHealthTracker sourceHealthTracker = mock(SourceHealthTracker.class);
        SourceHealthService sourceHealthService = new SourceHealthService(
                scriptRegistry, sourceHealthTracker, searchProperties);
        when(dataSourceRegistry.getDataSourceByType(anyString())).thenReturn(pictureDataSource);

        searchFacade = new SearchFacade(dataSourceRegistry, webSearchDataSource, searchProperties,
                new SensitiveWordManager(), Executors.newFixedThreadPool(4),
                searchResultProcessor, sourceHealthService);
    }

    @Test
    @DisplayName("全源聚合返回网页和图片结果")
    void should_aggregate_web_and_picture() {
        stubWebSearchNormal();
        stubPictureSourceNormal();

        SearchRequest request = new SearchRequest();
        request.setSearchText("java");
        SearchVO searchVO = searchFacade.searchAll(request);

        assertNotNull(searchVO);
        assertNotNull(searchVO.getWebList());
        assertNotNull(searchVO.getPictureList());
    }

    @Test
    @DisplayName("单源异常时其他源仍正常返回")
    void should_degrade_single_failed_source() {
        stubWebSearchNormal();
        doThrow(new RuntimeException("picture down")).when(pictureDataSource)
                .doSearch(anyString(), anyLong(), anyLong(), any());

        SearchRequest request = new SearchRequest();
        request.setSearchText("java");
        SearchVO searchVO = searchFacade.searchAll(request);

        assertNotNull(searchVO);
        assertEquals(0, searchVO.getPictureList().size());
        assertNotNull(searchVO.getWebList());
    }

    @Test
    @DisplayName("空关键词直接拒绝")
    void should_reject_blank_keyword() {
        SearchRequest request = new SearchRequest();
        request.setSearchText("  ");
        assertThrows(BusinessException.class, () -> searchFacade.searchAll(request));
    }

    @Test
    @DisplayName("未注册类型直接拒绝")
    void should_reject_unregistered_type() {
        when(dataSourceRegistry.isRegistered("hack")).thenReturn(false);
        SearchRequest request = new SearchRequest();
        request.setSearchText("java");
        request.setType("hack");
        assertThrows(BusinessException.class, () -> searchFacade.searchByType(request));
    }

    @Test
    @DisplayName("只带标签筛选时允许空关键词")
    void should_allow_blank_keyword_with_tag_filter() {
        when(dataSourceRegistry.isRegistered("anime")).thenReturn(true);
        doReturn(new Page<>(1, 10, 0)).when(pictureDataSource)
                .doSearch(anyString(), anyLong(), anyLong(), any(), any(), any());
        SearchRequest request = new SearchRequest();
        request.setType("anime");
        request.setSearchText("  ");
        SearchFilters filters = new SearchFilters();
        filters.setTagsInclude(List.of("萝莉"));
        request.setFilters(filters);

        SearchVO searchVO = searchFacade.searchByType(request);

        assertNotNull(searchVO);
    }

    private void stubWebSearchNormal() {
        Page<com.elaina.search.datasource.web.WebResult> webPage = new Page<>(1, 10, 0);
        webPage.setRecords(List.of());
        doReturn(webPage).when(webSearchDataSource).doSearch(anyString(), anyLong(), anyLong());
    }

    private void stubPictureSourceNormal() {
        doReturn(new Page<>(1, 10, 0)).when(pictureDataSource)
                .doSearch(anyString(), anyLong(), anyLong());
    }
}
