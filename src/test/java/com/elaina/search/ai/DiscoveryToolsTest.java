package com.elaina.search.ai;
import com.elaina.search.ai.agent.AgentChatResponse;
import com.elaina.search.ai.agent.AgentResultCache;
import com.elaina.search.ai.tools.DiscoveryTools;
import com.elaina.search.ai.tools.SiteCapabilityTools;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.datasource.DataSourceRegistry;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.model.GalleryItem;
import com.elaina.search.model.dto.favorite.FavoriteAddRequest;
import com.elaina.search.model.vo.personal.TasteProfileVO;
import com.elaina.search.service.personal.DiscoveryService;
import com.elaina.search.service.personal.FavoriteService;
import com.elaina.search.service.personal.SubscriptionService;
import com.elaina.search.service.personal.TasteProfileService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 发掘工具与收藏工具测试：画像选词、跨源聚合、已收藏排除、按序号收藏
 *
 * @author elaina
 */
class DiscoveryToolsTest {

    private DataSourceRegistry dataSourceRegistry;

    private TasteProfileService tasteProfileService;

    private FavoriteService favoriteService;

    private DiscoveryService discoveryService;

    private AgentResultCache agentResultCache;

    private DiscoveryTools discoveryTools;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        dataSourceRegistry = mock(DataSourceRegistry.class);
        tasteProfileService = mock(TasteProfileService.class);
        favoriteService = mock(FavoriteService.class);
        discoveryService = mock(DiscoveryService.class);
        when(discoveryService.filterExistingKeys(anyLong(), any())).thenReturn(Set.of());
        agentResultCache = new AgentResultCache();
        discoveryTools = new DiscoveryTools(dataSourceRegistry, tasteProfileService,
                favoriteService, discoveryService, agentResultCache);
    }

    private void givenTasteKeywords() {
        TasteProfileVO profile = TasteProfileVO.builder()
                .keywords(List.of(
                        TasteProfileVO.KeywordWeight.builder().keyword("elaina").weight(9).build(),
                        TasteProfileVO.KeywordWeight.builder().keyword("rem").weight(5).build()))
                .tags(List.of())
                .build();
        when(tasteProfileService.getMyProfile(9L)).thenReturn(profile);
        when(tasteProfileService.resolveUserIdFromSession("s-1")).thenReturn(9L);
    }

    @SuppressWarnings("unchecked")
    private void givenSource(String type, GalleryItem... items) {
        TypedDataSource<GalleryItem> dataSource = mock(TypedDataSource.class);
        Page<GalleryItem> page = new Page<>(1, 5);
        page.setRecords(List.of(items));
        when(dataSource.doSearch(any(), anyLong(), anyLong(), any())).thenAnswer(invocation -> page);
        when(dataSourceRegistry.getDataSourceByType(type)).thenAnswer(invocation -> dataSource);
    }

    private static String dbgInfo(List<AgentChatResponse.ResultBlock> blocks) {
        return blocks.stream()
                .map(b -> b.getType() + ":" + b.getItems().size())
                .collect(java.util.stream.Collectors.joining(","));
    }

    private static GalleryItem gallery(String title, String kind, String sourceUrl) {
        return GalleryItem.builder().kind(kind).title(title)
                .url("https://example.com/" + title).sourceUrl(sourceUrl).build();
    }

    @Test
    @DisplayName("发掘：按画像关键词跨源拉取，已收藏条目被排除，候选进入结果缓存")
    void should_discover_and_exclude_favorited() {
        givenTasteKeywords();
        givenSource("illustration",
                gallery("图A", "image", "https://example.com/a"),
                gallery("图B", "image", "https://example.com/b"));
        givenSource("album", gallery("专栏C", "gallery", "https://example.com/c"));
        // a 与 c 已收藏 → 只剩 b
        when(favoriteService.listExistingKeys(eq(9L), any())).thenReturn(List.of(
                "illustration:https://example.com/a", "album:https://example.com/c"));

        String summary = discoveryTools.discoverNewContent("s-1", null);

        // 图A 与 专栏C 已收藏；图B 被两个关键词各命中一次但同内容去重 → 只显示 1 条
        assertTrue(summary.contains("已发掘 1 条新内容"), "summary=" + summary);
        List<AgentChatResponse.ResultBlock> blocks = agentResultCache.drain("s-1");
        assertEquals(1, blocks.size(), "blocks=" + dbgInfo(blocks));
        assertEquals("illustration", blocks.get(0).getType());
        assertEquals(1, blocks.get(0).getItems().size(), "items=" + dbgInfo(blocks));
    }

    @Test
    @DisplayName("发掘：画像为空且无关键词时引导用户")
    void should_guide_when_profile_empty() {
        when(tasteProfileService.getMyProfile(9L)).thenReturn(
                TasteProfileVO.builder().tags(List.of()).keywords(List.of()).build());
        when(tasteProfileService.resolveUserIdFromSession("s-1")).thenReturn(9L);
        String summary = discoveryTools.discoverNewContent("s-1", null);
        assertTrue(summary.contains("画像还是空的"));
    }

    @Test
    @DisplayName("发掘：显式关键词优先于画像")
    void should_prefer_explicit_keyword() {
        givenSource("illustration", gallery("定向图", "image", "https://example.com/d"));
        when(tasteProfileService.resolveUserIdFromSession("s-1")).thenReturn(9L);
        String summary = discoveryTools.discoverNewContent("s-1", "Frieren");
        assertTrue(summary.contains("Frieren"));
        assertTrue(summary.contains("已发掘 1 条新内容"));
    }

    @Test
    @DisplayName("收藏工具：从最近一轮结果按类型与序号定位条目")
    void should_favorite_item_from_latest_blocks() {
        SiteCapabilityTools tools = new SiteCapabilityTools(
                agentResultCache, favoriteService,
                mock(SubscriptionService.class), tasteProfileService);
        agentResultCache.putLatest("s-1", List.of(new AgentChatResponse.ResultBlock("album",
                List.of(gallery("专栏1", "gallery", "https://example.com/c1"),
                        gallery("专栏2", "gallery", "https://example.com/c2")))));
        when(tasteProfileService.resolveUserIdFromSession("s-1")).thenReturn(9L);

        String message = tools.addToFavorites("s-1", "album", 2);

        assertTrue(message.contains("专栏2"));
        ArgumentCaptor<FavoriteAddRequest> captor = ArgumentCaptor.forClass(FavoriteAddRequest.class);
        verify(favoriteService).addFavorite(captor.capture(), eq(9L));
        assertEquals("https://example.com/c2", captor.getValue().getContentKey());
        assertEquals("album", captor.getValue().getContentType());
    }

    @Test
    @DisplayName("收藏工具：序号越界给出可用范围")
    void should_reject_out_of_range_index() {
        SiteCapabilityTools tools = new SiteCapabilityTools(
                agentResultCache, favoriteService,
                mock(SubscriptionService.class), tasteProfileService);
        agentResultCache.putLatest("s-1", List.of(new AgentChatResponse.ResultBlock("album",
                List.of(gallery("专栏1", "gallery", "https://example.com/c1")))));
        when(tasteProfileService.resolveUserIdFromSession("s-1")).thenReturn(9L);
        String message = tools.addToFavorites("s-1", "album", 5);
        assertTrue(message.contains("超出范围"));
    }
}
