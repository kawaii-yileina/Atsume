package com.elaina.search.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.config.discover.DiscoverProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.mapper.discover.DiscoverCacheMapper;
import com.elaina.search.model.entity.discover.DiscoverCache;
import com.elaina.search.model.entity.personal.FavoriteItem;
import com.elaina.search.model.vo.discover.DiscoverAnimeFeedVO;
import com.elaina.search.model.vo.discover.DiscoverAnimeVO;
import com.elaina.search.model.vo.discover.DiscoverArchiveFeedVO;
import com.elaina.search.model.vo.discover.DiscoverDayVO;
import com.elaina.search.model.vo.work.WatchProgressVO;
import com.elaina.search.service.impl.discover.DiscoverServiceImpl;
import com.elaina.search.service.personal.FavoriteService;
import com.elaina.search.service.personal.WatchProgressService;
import com.elaina.search.service.work.AnimeCalendarService;
import com.elaina.search.service.work.AnimeCalendarService.CalendarDay;
import com.elaina.search.service.work.AnimeCalendarService.CalendarItem;
import com.elaina.search.service.work.AnimeArchiveService;
import com.elaina.search.service.work.AnimeArchiveService.ArchiveItem;
import com.elaina.search.service.work.DramaUpdateService;
import com.elaina.search.service.work.DramaUpdateService.DramaItem;
import com.elaina.search.utils.text.JsonUtils;
import com.elaina.search.utils.http.BangumiEndpointResolver;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 发现页：热门排序、缓存降级、个人数据叠加
 *
 * @author elaina
 */
class DiscoverServiceImplTest {

    private DiscoverCacheMapper cacheMapper;

    private AnimeCalendarService calendarService;

    private AnimeArchiveService archiveService;

    private DramaUpdateService dramaUpdateService;

    private WatchProgressService watchProgressService;

    private FavoriteService favoriteService;

    private DiscoverProperties properties;

    private BangumiEndpointResolver endpointResolver;

    private DiscoverServiceImpl service;

    @BeforeEach
    void setUp() {
        cacheMapper = mock(DiscoverCacheMapper.class);
        calendarService = mock(AnimeCalendarService.class);
        archiveService = mock(AnimeArchiveService.class);
        dramaUpdateService = mock(DramaUpdateService.class);
        watchProgressService = mock(WatchProgressService.class);
        favoriteService = mock(FavoriteService.class);
        properties = new DiscoverProperties();
        properties.setHotSize(12);
        properties.setArchiveInitialPages(1);
        endpointResolver = mock(BangumiEndpointResolver.class);
        service = new DiscoverServiceImpl(cacheMapper, calendarService, archiveService,
                dramaUpdateService, watchProgressService, favoriteService, properties,
                endpointResolver);
    }

    private CalendarItem item(long id, String title, double score, int doing) {
        return new CalendarItem(id, title, title, "https://img/" + id + ".jpg",
                score, doing, "2026-10-01", 0, List.of());
    }

    private CalendarItem taggedItem(long id, String title, int totalEpisodes,
                                    List<String> tags) {
        return new CalendarItem(id, title, title, "https://img/" + id + ".jpg",
                8.0, 100, "2026-10-01", totalEpisodes, tags);
    }

    private List<CalendarDay> week(CalendarItem... items) {
        List<CalendarDay> days = new ArrayList<>();
        for (int day = 1; day <= 7; day++) {
            days.add(new CalendarDay(day, day == 1 ? List.of(items) : List.of()));
        }
        return days;
    }

    private DiscoverCache cacheRow(String payload, LocalDateTime expiresAt, String error) {
        DiscoverCache row = new DiscoverCache();
        row.setCacheKey("anime:calendar:v7");
        row.setPayloadJson(payload);
        row.setFetchedAt(LocalDateTime.now().minusHours(2));
        row.setExpiresAt(expiresAt);
        row.setLastError(error);
        return row;
    }

    @Test
    @DisplayName("热门：评分与在追人数归一化后取平均，热度能补偿口碑")
    void should_rank_hot_by_average_of_score_and_doing() {
        when(calendarService.fetch()).thenReturn(week(
                item(1, "高分冷门", 9.0, 100),
                item(2, "口碑热度均衡", 7.0, 1000),
                item(3, "低分高热", 5.0, 5000)));

        DiscoverAnimeFeedVO feed = service.animeFeed();

        assertEquals(List.of("口碑热度均衡", "低分高热", "高分冷门"),
                feed.getHot().stream().map(DiscoverAnimeVO::getTitle).toList());
    }

    @Test
    @DisplayName("热门：没有评分的条目仍然保留，不会直接消失")
    void should_keep_item_without_score() {
        when(calendarService.fetch()).thenReturn(week(
                item(1, "有评分", 8.0, 500),
                item(2, "暂无评分", 0, 500)));

        DiscoverAnimeFeedVO feed = service.animeFeed();

        assertEquals(2, feed.getHot().size());
        assertTrue(feed.getHot().stream().anyMatch(item -> "暂无评分".equals(item.getTitle())));
    }

    @Test
    @DisplayName("条目：总集数和分组标签一起返回，载体标签不进入筛选")
    void should_map_episodes_and_grouped_tags() {
        when(calendarService.fetch()).thenReturn(week(taggedItem(1, "带标签的番", 12,
                List.of("TV", "日本", "奇幻", "战斗", "漫画改"))));

        DiscoverAnimeFeedVO feed = service.animeFeed();

        DiscoverAnimeVO anime = feed.getHot().get(0);
        assertEquals(12, anime.getTotalEpisodes());
        assertEquals(List.of("奇幻", "战斗"), anime.getGenres());
        assertEquals(List.of("漫画改"), anime.getSources());
        assertEquals(List.of("日本"), anime.getRegions());
    }

    @Test
    @DisplayName("条目：没有集数和标签时返回空列表，前端按缺失处理")
    void should_leave_empty_tags_when_source_has_none() {
        when(calendarService.fetch()).thenReturn(week(item(1, "无标签的番", 8.0, 100)));

        DiscoverAnimeVO anime = service.animeFeed().getHot().get(0);

        assertEquals(0, anime.getTotalEpisodes());
        assertTrue(anime.getGenres().isEmpty());
        assertTrue(anime.getSources().isEmpty());
        assertTrue(anime.getRegions().isEmpty());
    }

    void should_return_seven_days_even_when_source_omits_days() {
        when(calendarService.fetch()).thenReturn(List.of(
                new CalendarDay(1, List.of(item(1, "周一番", 8.0, 100)))));

        DiscoverAnimeFeedVO feed = service.animeFeed();

        assertEquals(7, feed.getWeek().size());
        assertEquals(1, feed.getWeek().get(0).getItems().size());
        assertTrue(feed.getWeek().get(6).getItems().isEmpty());
    }

    @Test
    @DisplayName("缓存命中：不访问外部接口，直接返回缓存")
    void should_use_fresh_cache_without_calling_bangumi() {
        DiscoverAnimeFeedVO cached = DiscoverAnimeFeedVO.builder()
                .updatedAt("2026-11-20T10:00:00")
                .week(List.of(DiscoverDayVO.builder().weekday(1).items(List.of()).build()))
                .hot(List.of())
                .build();
        when(cacheMapper.selectById("anime:calendar:v7")).thenReturn(
                cacheRow(JsonUtils.toJson(cached), LocalDateTime.now().plusHours(1), null));
        when(watchProgressService.page(1, 20)).thenReturn(new Page<>(1, 20));
        when(favoriteService.listMyFavorites("anime", "watching", 1, 200))
                .thenReturn(new Page<>(1, 200));

        DiscoverAnimeFeedVO feed = service.animeFeed();

        assertFalse(feed.isStale());
        assertEquals("2026-11-20T10:00:00", feed.getUpdatedAt());
        verify(calendarService, never()).fetch();
    }

    @Test
    @DisplayName("缓存过期：先用旧数据并标记 stale，失败原因透传给前端")
    void should_return_stale_cache_with_error() {
        DiscoverAnimeFeedVO cached = DiscoverAnimeFeedVO.builder()
                .updatedAt("2026-11-19T10:00:00")
                .week(List.of())
                .hot(List.of())
                .build();
        when(cacheMapper.selectById("anime:calendar:v7")).thenReturn(
                cacheRow(JsonUtils.toJson(cached), LocalDateTime.now().minusHours(1),
                        "无法连接 Bangumi，请检查网络或代理设置后重试。"));
        when(watchProgressService.page(1, 20)).thenReturn(new Page<>(1, 20));
        when(favoriteService.listMyFavorites("anime", "watching", 1, 200))
                .thenReturn(new Page<>(1, 200));

        DiscoverAnimeFeedVO feed = service.animeFeed();

        assertTrue(feed.isStale());
        assertEquals("无法连接 Bangumi，请检查网络或代理设置后重试。", feed.getError());
        verify(calendarService, never()).fetch();
    }

    @Test
    @DisplayName("首次加载失败：返回空页和可读原因，不抛给前端")
    void should_return_empty_feed_when_first_load_fails() {
        when(cacheMapper.selectById("anime:calendar:v7")).thenReturn(null);
        when(calendarService.fetch()).thenThrow(new IllegalStateException("timeout"));
        when(watchProgressService.page(1, 20)).thenReturn(new Page<>(1, 20));
        when(favoriteService.listMyFavorites("anime", "watching", 1, 200))
                .thenReturn(new Page<>(1, 200));

        DiscoverAnimeFeedVO feed = service.animeFeed();

        assertTrue(feed.isStale());
        assertEquals("无法连接 Bangumi，请检查网络或代理设置后重试。", feed.getError());
        assertTrue(feed.getWeek().isEmpty());
    }

    @Test
    @DisplayName("手动刷新失败：保留旧缓存并写入错误原因")
    void should_keep_cache_and_store_error_when_refresh_fails() {
        DiscoverCache existing = cacheRow("{}", LocalDateTime.now().minusHours(1), null);
        when(cacheMapper.selectById("anime:calendar:v7")).thenReturn(existing);
        when(calendarService.fetch()).thenThrow(new IllegalStateException("timeout"));

        assertThrows(BusinessException.class, () -> service.refreshAnime());
        assertEquals("无法连接 Bangumi，请检查网络或代理设置后重试。", existing.getLastError());
        verify(cacheMapper).updateById(existing);
    }

    @Test
    @DisplayName("继续观看：只保留番剧，最多 4 条")
    void should_filter_and_limit_continue_watching() {
        List<WatchProgressVO> records = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            records.add(WatchProgressVO.builder().contentType("anime")
                    .contentKey("https://bgm.tv/subject/" + i).title("番" + i).build());
        }
        records.add(WatchProgressVO.builder().contentType("novel")
                .contentKey("https://novel/1").title("小说").build());
        when(cacheMapper.selectById("anime:calendar:v7")).thenReturn(
                cacheRow(JsonUtils.toJson(DiscoverAnimeFeedVO.builder()
                        .week(List.of()).hot(List.of()).build()),
                        LocalDateTime.now().plusHours(1), null));
        Page<WatchProgressVO> progressPage = new Page<>(1, 20);
        progressPage.setRecords(records);
        when(watchProgressService.page(1, 20)).thenReturn(progressPage);
        when(favoriteService.listMyFavorites("anime", "watching", 1, 200))
                .thenReturn(new Page<>(1, 200));

        DiscoverAnimeFeedVO feed = service.animeFeed();

        assertEquals(4, feed.getContinueWatching().size());
        assertTrue(feed.getContinueWatching().stream()
                .allMatch(item -> "anime".equals(item.getContentType())));
    }

    @Test
    @DisplayName("在看标记：只取在看状态的内容键，去重后返回")
    void should_collect_watching_keys() {
        FavoriteItem first = new FavoriteItem();
        first.setContentKey("https://bgm.tv/subject/1");
        FavoriteItem duplicate = new FavoriteItem();
        duplicate.setContentKey("https://bgm.tv/subject/1");
        FavoriteItem second = new FavoriteItem();
        second.setContentKey("https://bgm.tv/subject/2");
        when(cacheMapper.selectById("anime:calendar:v7")).thenReturn(
                cacheRow(JsonUtils.toJson(DiscoverAnimeFeedVO.builder()
                        .week(List.of()).hot(List.of()).build()),
                        LocalDateTime.now().plusHours(1), null));
        when(watchProgressService.page(1, 20)).thenReturn(new Page<>(1, 20));
        Page<FavoriteItem> favoritePage = new Page<>(1, 200);
        favoritePage.setRecords(List.of(first, duplicate, second));
        when(favoriteService.listMyFavorites("anime", "watching", 1, 200))
                .thenReturn(favoritePage);

        DiscoverAnimeFeedVO feed = service.animeFeed();

        assertEquals(List.of("https://bgm.tv/subject/1", "https://bgm.tv/subject/2"),
                feed.getWatchingKeys());
    }

    @Test
    @DisplayName("后台刷新：缓存新鲜时跳过，过期时重新抓取")
    void should_refresh_only_when_expired() {
        when(cacheMapper.selectById("anime:calendar:v7")).thenReturn(
                cacheRow("{}", LocalDateTime.now().plusHours(1), null));
        service.refreshIfExpired();
        verify(calendarService, never()).fetch();

        when(cacheMapper.selectById("anime:calendar:v7")).thenReturn(
                cacheRow("{}", LocalDateTime.now().minusHours(1), null));
        when(calendarService.fetch()).thenReturn(week(item(1, "新番", 8.0, 10)));
        service.refreshIfExpired();
        verify(calendarService).fetch();
        verify(cacheMapper).updateById(org.mockito.ArgumentMatchers.any(DiscoverCache.class));
    }

    @Test
    @DisplayName("后台刷新失败：不抛异常，写入错误并保留旧内容")
    void should_not_throw_when_background_refresh_fails() {
        DiscoverCache existing = cacheRow("{}", LocalDateTime.now().minusHours(1), null);
        when(cacheMapper.selectById("anime:calendar:v7")).thenReturn(existing);
        when(calendarService.fetch()).thenThrow(new IllegalStateException("timeout"));

        service.refreshIfExpired();

        assertEquals("无法连接 Bangumi，请检查网络或代理设置后重试。", existing.getLastError());
        assertEquals("{}", existing.getPayloadJson());
        verify(cacheMapper).updateById(existing);
    }

    @Test
    @DisplayName("刷新成功：覆盖缓存、计算过期时间并清空错误")
    void should_clear_error_when_refresh_succeeds() {
        when(cacheMapper.selectById("anime:calendar:v7")).thenReturn(
                cacheRow("", null, "旧错误"));
        when(calendarService.fetch()).thenReturn(week(item(1, "新番", 8.0, 10)));
        when(watchProgressService.page(1, 20)).thenReturn(new Page<>(1, 20));
        when(favoriteService.listMyFavorites("anime", "watching", 1, 200))
                .thenReturn(new Page<>(1, 200));

        DiscoverAnimeFeedVO feed = service.refreshAnime();

        assertFalse(feed.isStale());
        assertNull(feed.getError());
        org.mockito.ArgumentCaptor<DiscoverCache> captor =
                org.mockito.ArgumentCaptor.forClass(DiscoverCache.class);
        verify(cacheMapper).updateById(captor.capture());
        assertEquals("", captor.getValue().getLastError());
        org.junit.jupiter.api.Assertions.assertNotNull(captor.getValue().getExpiresAt());
        verify(favoriteService).listMyFavorites(eq("anime"), eq("watching"), eq(1L), eq(200L));
    }

    private DramaItem dramaItem(long id, String title, String category) {
        return new DramaItem(id, title, "", "https://pic/" + id + ".jpg", category,
                "movie".equals(category) ? "动作片" : "国产剧",
                "movie".equals(category) ? "HD国语" : "更新至第 12 集",
                "2026", "大陆", "2026-11-22 10:20:19");
    }

    private DiscoverCache dramaCacheRow(String payload, LocalDateTime expiresAt, String error) {
        DiscoverCache row = new DiscoverCache();
        row.setCacheKey("drama:latest:v1");
        row.setPayloadJson(payload);
        row.setFetchedAt(LocalDateTime.now().minusHours(2));
        row.setExpiresAt(expiresAt);
        row.setLastError(error);
        return row;
    }

    @Test
    @DisplayName("影视：首次加载抓取后写入独立缓存，电影和连续剧字段完整")
    void should_fetch_and_cache_drama_feed() {
        when(dramaUpdateService.fetch()).thenReturn(List.of(
                dramaItem(1, "最近上线的电影", "movie"),
                dramaItem(2, "连载中的剧", "series")));

        com.elaina.search.model.vo.discover.DiscoverDramaFeedVO feed = service.dramaFeed();

        assertEquals(2, feed.getItems().size());
        assertEquals("movie", feed.getItems().get(0).getCategory());
        assertEquals("series", feed.getItems().get(1).getCategory());
        assertEquals("https://cj.ffzyapi.com/api.php/provide/vod/?ac=detail&ids=1",
                feed.getItems().get(0).getDetailUrl());
        org.mockito.ArgumentCaptor<DiscoverCache> captor =
                org.mockito.ArgumentCaptor.forClass(DiscoverCache.class);
        verify(cacheMapper).insert(captor.capture());
        assertEquals("drama:latest:v1", captor.getValue().getCacheKey());
        assertFalse(captor.getValue().getPayloadJson().isBlank());
    }

    @Test
    @DisplayName("影视：命中过期缓存时返回旧数据并标记 stale")
    void should_return_stale_drama_cache_without_fetching() {
        com.elaina.search.model.vo.discover.DiscoverDramaFeedVO cached =
                com.elaina.search.model.vo.discover.DiscoverDramaFeedVO.builder()
                        .updatedAt("2026-11-22T10:00:00")
                        .items(List.of())
                        .build();
        when(cacheMapper.selectById("drama:latest:v1")).thenReturn(
                dramaCacheRow(JsonUtils.toJson(cached), LocalDateTime.now().minusMinutes(5), null));

        com.elaina.search.model.vo.discover.DiscoverDramaFeedVO feed = service.dramaFeed();

        assertTrue(feed.isStale());
        verify(dramaUpdateService, never()).fetch();
    }

    @Test
    @DisplayName("影视：首次抓取失败时返回空列表和可读原因")
    void should_return_empty_drama_feed_when_first_fetch_fails() {
        when(dramaUpdateService.fetch()).thenThrow(new IllegalStateException("timeout"));

        com.elaina.search.model.vo.discover.DiscoverDramaFeedVO feed = service.dramaFeed();

        assertTrue(feed.getItems().isEmpty());
        assertEquals("无法连接非凡资源，请检查网络或代理设置后重试。", feed.getError());
    }

    @Test
    @DisplayName("影视：手动刷新失败时保留旧缓存并抛出可读错误")
    void should_keep_drama_cache_when_refresh_fails() {
        DiscoverCache existing = dramaCacheRow("{}", LocalDateTime.now().minusMinutes(1), null);
        when(cacheMapper.selectById("drama:latest:v1")).thenReturn(existing);
        when(dramaUpdateService.fetch()).thenThrow(new IllegalStateException("timeout"));

        BusinessException error = assertThrows(BusinessException.class, () -> service.refreshDrama());

        assertEquals("无法连接非凡资源，请检查网络或代理设置后重试。", error.getMessage());
        assertEquals("无法连接非凡资源，请检查网络或代理设置后重试。", existing.getLastError());
        assertEquals("{}", existing.getPayloadJson());
    }

    private ArchiveItem archiveItem(long id, String title, double score, int doing, int year) {
        return archiveItem(id, title, score, doing, year, 1000);
    }

    private ArchiveItem archiveItem(long id, String title, double score, int doing, int year,
                                    int rated) {
        return new ArchiveItem(id, title, title, "https://pic/" + id + ".jpg", score,
                rated, doing, year + "-07-01", 12, List.of("奇幻", "TV", "日本"));
    }

    private DiscoverCache archiveCacheRow(int year, int page, String payload,
                                          LocalDateTime expiresAt) {
        DiscoverCache row = new DiscoverCache();
        row.setCacheKey("anime:archive:" + year + ":p" + page + ":v2");
        row.setPayloadJson(payload);
        row.setFetchedAt(LocalDateTime.now().minusDays(2));
        row.setExpiresAt(expiresAt);
        return row;
    }

    private List<ArchiveItem> archivePage(int year, int startId, int count) {
        List<ArchiveItem> items = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            int id = startId + index;
            items.add(archiveItem(id, "第 " + id + " 部", 8.0 - index * 0.1, 1000, year));
        }
        return items;
    }

    @Test
    @DisplayName("往季：不传年份时默认上一年，并给出可选年份")
    void should_default_archive_to_last_year() {
        int lastYear = LocalDate.now().getYear() - 1;
        when(cacheMapper.selectById("anime:archive:" + lastYear + ":p1:v2")).thenReturn(null);
        when(archiveService.fetchPage(lastYear, 1))
                .thenReturn(List.of(archiveItem(1, "去年的热门", 8.0, 5000, lastYear)));

        DiscoverArchiveFeedVO feed = service.archiveFeed(null, 1);

        assertEquals(1, feed.getItems().size());
        assertEquals(lastYear, feed.getAvailableYears().get(0));
        assertEquals(1990, feed.getAvailableYears().get(feed.getAvailableYears().size() - 1));
        verify(archiveService).fetchPage(lastYear, 1);
    }

    @Test
    @DisplayName("往季：多年合并后按贝叶斯加权分排序")
    void should_merge_years_and_rank_by_weighted_score() {
        when(cacheMapper.selectById("anime:archive:2024:p1:v2")).thenReturn(null);
        when(cacheMapper.selectById("anime:archive:2023:p1:v2")).thenReturn(null);
        // 老番评分更高但热度低，必须排在近年高热作品前面
        when(archiveService.fetchPage(2024, 1))
                .thenReturn(List.of(archiveItem(10, "近年热门", 8.0, 9000, 2024)));
        when(archiveService.fetchPage(2023, 1))
                .thenReturn(List.of(archiveItem(20, "老番高分", 9.0, 10, 2023)));

        DiscoverArchiveFeedVO feed = service.archiveFeed(List.of(2023, 2024), 1);

        assertEquals(List.of(20L, 10L),
                feed.getItems().stream().map(DiscoverAnimeVO::getBangumiId).toList());
        assertTrue(feed.getFailedYears().isEmpty());
        assertNull(feed.getError());
    }

    @Test
    @DisplayName("往季：整页返回 20 条时标记还有更多")
    void should_mark_has_more_when_last_page_is_full() {
        when(cacheMapper.selectById("anime:archive:2024:p1:v2")).thenReturn(null);
        when(archiveService.fetchPage(2024, 1)).thenReturn(archivePage(2024, 100, 20));

        DiscoverArchiveFeedVO feed = service.archiveFeed(List.of(2024), 1);

        assertEquals(20, feed.getItems().size());
        assertTrue(feed.isHasMore());
        assertEquals(1, feed.getPages());
    }

    @Test
    @DisplayName("往季：增加页数会继续抓后续页，末页不足时不再标记更多")
    void should_load_additional_pages_on_demand() {
        when(cacheMapper.selectById("anime:archive:2024:p1:v2")).thenReturn(null);
        when(cacheMapper.selectById("anime:archive:2024:p2:v1")).thenReturn(null);
        when(archiveService.fetchPage(2024, 1)).thenReturn(archivePage(2024, 100, 20));
        when(archiveService.fetchPage(2024, 2)).thenReturn(archivePage(2024, 200, 5));

        DiscoverArchiveFeedVO feed = service.archiveFeed(List.of(2024), 3);

        assertEquals(25, feed.getItems().size());
        assertFalse(feed.isHasMore());
        assertEquals(3, feed.getPages());
        verify(archiveService, never()).fetchPage(2024, 3);
    }

    @Test
    @DisplayName("往季：按贝叶斯加权排序，低人数高分不会压过高人数")
    void should_rank_archive_by_bayesian_score() {
        when(cacheMapper.selectById("anime:archive:2025:p1:v2")).thenReturn(null);
        when(archiveService.fetchPage(2025, 1)).thenReturn(List.of(
                archiveItem(10, "二十人评的高分", 9.0, 100, 2025, 20),
                archiveItem(20, "五千人评的佳作", 8.0, 100, 2025, 5000)));

        DiscoverArchiveFeedVO feed = service.archiveFeed(List.of(2025), 1);

        assertEquals(List.of(20L, 10L),
                feed.getItems().stream().map(DiscoverAnimeVO::getBangumiId).toList());
    }

    @Test
    @DisplayName("往季：命中新鲜缓存时不请求接口")
    void should_use_fresh_archive_cache() {
        DiscoverAnimeVO cached = DiscoverAnimeVO.builder()
                .bangumiId(1L).title("缓存里的番").score(8.0).doing(1000).build();
        when(cacheMapper.selectById("anime:archive:2024:p1:v2")).thenReturn(
                archiveCacheRow(2024, 1, JsonUtils.toJson(List.of(cached)),
                        LocalDateTime.now().plusDays(3)));

        DiscoverArchiveFeedVO feed = service.archiveFeed(List.of(2024), 1);

        assertEquals(1, feed.getItems().size());
        assertEquals("缓存里的番", feed.getItems().get(0).getTitle());
        verify(archiveService, never()).fetchPage(2024, 1);
    }

    @Test
    @DisplayName("往季：抓取失败时退回过期缓存并标记 stale")
    void should_fallback_to_expired_archive_cache() {
        DiscoverAnimeVO cached = DiscoverAnimeVO.builder()
                .bangumiId(2L).title("过期缓存").score(7.5).doing(800).build();
        when(cacheMapper.selectById("anime:archive:2024:p1:v2")).thenReturn(
                archiveCacheRow(2024, 1, JsonUtils.toJson(List.of(cached)),
                        LocalDateTime.now().minusHours(1)));
        when(archiveService.fetchPage(2024, 1))
                .thenThrow(new IllegalStateException("timeout"));

        DiscoverArchiveFeedVO feed = service.archiveFeed(List.of(2024), 1);

        assertTrue(feed.isStale());
        assertEquals(1, feed.getItems().size());
        assertTrue(feed.getFailedYears().isEmpty());
        assertNull(feed.getError());
    }

    @Test
    @DisplayName("往季：某一年失败不影响其它年份，并说明哪年没取到")
    void should_report_failed_year_but_keep_others() {
        when(cacheMapper.selectById("anime:archive:2024:p1:v2")).thenReturn(null);
        when(cacheMapper.selectById("anime:archive:2023:p1:v2")).thenReturn(null);
        when(archiveService.fetchPage(2024, 1))
                .thenThrow(new IllegalStateException("timeout"));
        when(archiveService.fetchPage(2023, 1))
                .thenReturn(List.of(archiveItem(30, "正常年份", 8.0, 2000, 2023)));

        DiscoverArchiveFeedVO feed = service.archiveFeed(List.of(2024, 2023), 1);

        assertEquals(1, feed.getItems().size());
        assertEquals(List.of(2024), feed.getFailedYears());
        assertEquals("2024 年没有获取到，其它年份已经显示。", feed.getError());
    }

    @Test
    @DisplayName("往季：全部年份失败时抛出可读错误")
    void should_throw_when_all_archive_years_fail() {
        when(cacheMapper.selectById("anime:archive:2024:p1:v2")).thenReturn(null);
        when(archiveService.fetchPage(2024, 1))
                .thenThrow(new IllegalStateException("timeout"));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.refreshArchive(List.of(2024), 1));

        assertEquals("无法连接 Bangumi，请检查网络或代理设置后重试。", error.getMessage());
    }
}
