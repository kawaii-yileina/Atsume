package com.elaina.search.manager;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.datasource.web.WebResult;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.quality.SearchResultSanitizerRegistry;
import com.elaina.search.service.content.PostService;
import com.elaina.search.service.user.UserService;

import java.util.List;
import java.util.concurrent.Executors;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.config.search.SearchProperties;
import com.elaina.search.datasource.DataSourceRegistry;
import com.elaina.search.datasource.community.PostDataSource;
import com.elaina.search.datasource.community.UserDataSource;
import com.elaina.search.datasource.web.WebSearchDataSource;
import com.elaina.search.model.dto.search.SearchRequest;
import com.elaina.search.model.vo.search.SearchVO;
import com.elaina.search.quality.SearchResultSanitizerRegistry;
import com.elaina.search.quality.health.SourceHealthService;
import com.elaina.search.script.model.ScriptRegistry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 搜索门面单元测试：并发聚合 + 单源降级（高可用 §2.1 行为验证）
 *
 * @author elaina
 */
class SearchFacadeTest {

    private DataSourceRegistry dataSourceRegistry;

    private PostDataSource postDataSource;

    private UserDataSource userDataSource;

    private WebSearchDataSource webSearchDataSource;

    private com.elaina.search.service.content.PostService postService;

    private com.elaina.search.service.user.UserService userService;

    private SearchFacade searchFacade;

    @BeforeEach
    void setUp() {
        dataSourceRegistry = mock(DataSourceRegistry.class);
        postDataSource = mock(PostDataSource.class);
        userDataSource = mock(UserDataSource.class);
        webSearchDataSource = mock(WebSearchDataSource.class);
        postService = mock(com.elaina.search.service.content.PostService.class);
        userService = mock(com.elaina.search.service.user.UserService.class);

        SearchProperties searchProperties = new SearchProperties();
        // 清洗器注册表为空 = 不做任何过滤，测试聚焦聚合与降级逻辑
        SearchResultProcessor searchResultProcessor =
                new SearchResultProcessor(new SearchResultSanitizerRegistry(List.of()));
        ScriptRegistry scriptRegistry = mock(ScriptRegistry.class);
        when(scriptRegistry.getAccessibleDefinitions(any())).thenReturn(List.of());
        SourceHealthService sourceHealthService = new SourceHealthService(scriptRegistry, searchProperties);
        // 直接线程池加速测试（业务运行时为 searchQueryExecutor 池）
        searchFacade = new SearchFacade(dataSourceRegistry, postDataSource, userDataSource,
                webSearchDataSource, searchProperties, new SensitiveWordManager(),
                postService, userService, Executors.newFixedThreadPool(8),
                searchResultProcessor, sourceHealthService);
    }

    @Test
    @DisplayName("全源聚合：四个源正常时结果分区返回")
    void should_aggregate_all_sources() {
        stubWebSearchNormal();
        stubPictureSourceNormal();
        when(postService.searchFromEs(any())).thenReturn(new Page<>(1, 10, 0));
        when(postService.getPostVOPage(any())).thenReturn(new Page<>(1, 10, 0));
        when(userService.pageUsers(any(), any())).thenReturn(new Page<>(1, 10, 0));
        when(userService.getUserVOPage(any())).thenReturn(new Page<>(1, 10, 0));

        SearchRequest request = new SearchRequest();
        request.setSearchText("java");
        SearchVO searchVO = searchFacade.searchAll(request);

        assertNotNull(searchVO);
        assertNotNull(searchVO.getPostList());
        assertNotNull(searchVO.getUserList());
        assertNotNull(searchVO.getPictureList());
        assertNotNull(searchVO.getWebList());
    }

    @Test
    @DisplayName("单源降级：帖子源抛异常时聚合仍成功，其余源不受影响")
    void should_degrade_single_failed_source() {
        // 帖子链路抛异常 → 该源降级为空集合
        when(postService.searchFromEs(any())).thenThrow(new RuntimeException("es down"));
        // 用户源正常返回
        when(userService.pageUsers(any(), any())).thenReturn(new Page<>(1, 10, 0));
        when(userService.getUserVOPage(any())).thenReturn(new Page<>(1, 10, 0));
        // 网页源、图片源正常返回
        stubWebSearchNormal();
        stubPictureSourceNormal();

        SearchRequest request = new SearchRequest();
        request.setSearchText("java");
        SearchVO searchVO = searchFacade.searchAll(request);

        assertNotNull(searchVO);
        // 帖子源降级为空集合，其余源正常
        assertEquals(0, searchVO.getPostList().size());
        assertNotNull(searchVO.getUserList());
        assertNotNull(searchVO.getWebList());
    }

    /**
     * 桩：网页数据源正常返回（泛型通配需用 doReturn 绕过捕获）
     */
    private void stubWebSearchNormal() {
        Page<com.elaina.search.datasource.web.WebResult> webPage =
                new Page<>(1, 10, 0);
        webPage.setRecords(List.of());
        doReturn(webPage).when(webSearchDataSource).doSearch(anyString(), anyLong(), anyLong());
    }

    /**
     * 桩：注册器返回正常图片数据源（通配符捕获需 doReturn）
     */
    private void stubPictureSourceNormal() {
        com.elaina.search.datasource.TypedDataSource<?> pictureSource =
                mock(com.elaina.search.datasource.TypedDataSource.class);
        doReturn(new Page<>(1, 10, 0)).when(pictureSource)
                .doSearch(anyString(), anyLong(), anyLong());
        doReturn(pictureSource).when(dataSourceRegistry).getDataSourceByType(anyString());
    }

    @Test
    @DisplayName("空搜索词：拒绝并抛参数错误")
    void should_reject_blank_keyword() {
        SearchRequest request = new SearchRequest();
        request.setSearchText("  ");
        assertThrows(com.elaina.search.exception.BusinessException.class,
                () -> searchFacade.searchAll(request));
    }

    @Test
    @DisplayName("分类搜索：未注册类型抛参数错误（不进入数据源）")
    void should_reject_unregistered_type() {
        when(dataSourceRegistry.isRegistered("hack")).thenReturn(false);
        SearchRequest request = new SearchRequest();
        request.setSearchText("java");
        request.setType("hack");
        assertThrows(com.elaina.search.exception.BusinessException.class,
                () -> searchFacade.searchByType(request));
    }
}
