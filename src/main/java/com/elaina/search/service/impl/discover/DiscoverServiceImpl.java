package com.elaina.search.service.impl.discover;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.discover.DiscoverLimits;
import com.elaina.search.config.discover.DiscoverProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.mapper.discover.DiscoverCacheMapper;
import com.elaina.search.model.entity.discover.DiscoverCache;
import com.elaina.search.model.entity.personal.FavoriteItem;
import com.elaina.search.model.vo.discover.DiscoverAnimeFeedVO;
import com.elaina.search.model.vo.discover.DiscoverAnimeVO;
import com.elaina.search.model.vo.discover.DiscoverArchiveFeedVO;
import com.elaina.search.model.vo.discover.DiscoverDayVO;
import com.elaina.search.model.vo.discover.DiscoverDramaFeedVO;
import com.elaina.search.model.vo.discover.DiscoverDramaVO;
import com.elaina.search.model.vo.work.WatchProgressVO;
import com.elaina.search.service.discover.DiscoverService;
import com.elaina.search.service.personal.FavoriteService;
import com.elaina.search.service.personal.WatchProgressService;
import com.elaina.search.service.work.AnimeArchiveService;
import com.elaina.search.service.work.AnimeArchiveService.ArchiveItem;
import com.elaina.search.service.work.AnimeCalendarService;
import com.elaina.search.service.work.AnimeCalendarService.CalendarDay;
import com.elaina.search.service.work.AnimeCalendarService.CalendarItem;
import com.elaina.search.service.work.AnimeTagCategories;
import com.elaina.search.service.work.AnimeTagCategories.TagGroups;
import com.elaina.search.service.work.DramaUpdateService;
import com.elaina.search.service.work.DramaUpdateService.DramaItem;
import com.elaina.search.utils.http.BangumiEndpointResolver;
import com.elaina.search.utils.text.JsonUtils;
import com.fasterxml.jackson.core.type.TypeReference;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * 发现页实现。
 *
 * 排序口径：本季热门把评分和在追人数分别归一化后取平均，
 * 两边权重相同，既不让冷门高分作品掉队，也不让只有人数没有口碑的作品霸榜。
 *
 * 缓存口径：公共数据（放送表、热门）落盘；个人数据（继续观看、在看标记）
 * 每次请求再叠加，避免用户信息被写进共享缓存。
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class DiscoverServiceImpl implements DiscoverService {

    private static final String ANIME_CACHE_KEY = "anime:calendar:v7";

    private static final String DRAMA_CACHE_KEY = "drama:latest:v1";

    private static final String ARCHIVE_CACHE_PREFIX = "anime:archive:";

    private static final String ARCHIVE_CACHE_SUFFIX = ":v2";

    private static final String USER_ERROR = "无法连接 Bangumi，请检查网络或代理设置后重试。";

    private static final String DRAMA_USER_ERROR = "无法连接非凡资源，请检查网络或代理设置后重试。";

    private static final int CONTINUE_LIMIT = 4;

    private static final int WATCHING_LIMIT = 200;

    private final DiscoverCacheMapper cacheMapper;

    private final AnimeCalendarService animeCalendarService;

    private final AnimeArchiveService animeArchiveService;

    private final DramaUpdateService dramaUpdateService;

    private final WatchProgressService watchProgressService;

    private final FavoriteService favoriteService;

    private final DiscoverProperties properties;

    private final BangumiEndpointResolver endpointResolver;

    @Override
    public DiscoverAnimeFeedVO animeFeed() {
        LocalDateTime now = LocalDateTime.now();
        DiscoverCache row = cacheMapper.selectById(ANIME_CACHE_KEY);
        if (row != null && hasPayload(row)) {
            DiscoverAnimeFeedVO cached = readPayload(row);
            if (cached != null) {
                cached.setStale(isExpired(row, now));
                cached.setError(cached.isStale() ? blankToNull(row.getLastError()) : null);
                return attachUserData(applyCoverMirror(cached));
            }
        }
        // 首次安装或缓存损坏：同步抓一次，失败则返回空页和可读原因
        try {
            return attachUserData(fetchAndStore());
        } catch (RuntimeException e) {
            log.warn("discover anime first load failed, reason={}", e.toString());
            String message = row == null ? null : blankToNull(row.getLastError());
            return attachUserData(emptyFeed(message == null ? USER_ERROR : message));
        }
    }

    @Override
    public DiscoverAnimeFeedVO refreshAnime() {
        try {
            return attachUserData(fetchAndStore());
        } catch (RuntimeException e) {
            log.warn("discover anime refresh failed, reason={}", e.toString());
            storeError(ANIME_CACHE_KEY, USER_ERROR);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, USER_ERROR);
        }
    }

    @Override
    public DiscoverDramaFeedVO dramaFeed() {
        LocalDateTime now = LocalDateTime.now();
        DiscoverCache row = cacheMapper.selectById(DRAMA_CACHE_KEY);
        if (row != null && hasPayload(row)) {
            DiscoverDramaFeedVO cached = readDramaPayload(row);
            if (cached != null) {
                cached.setStale(isExpired(row, now));
                cached.setError(cached.isStale() ? blankToNull(row.getLastError()) : null);
                return cached;
            }
        }
        // 首次切到影视：同步抓一次，失败则返回空列表和可读原因
        try {
            return fetchAndStoreDrama();
        } catch (RuntimeException e) {
            log.warn("discover drama first load failed, reason={}", e.toString());
            String message = row == null ? null : blankToNull(row.getLastError());
            return emptyDramaFeed(message == null ? DRAMA_USER_ERROR : message);
        }
    }

    @Override
    public DiscoverDramaFeedVO refreshDrama() {
        try {
            return fetchAndStoreDrama();
        } catch (RuntimeException e) {
            log.warn("discover drama refresh failed, reason={}", e.toString());
            storeError(DRAMA_CACHE_KEY, DRAMA_USER_ERROR);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, DRAMA_USER_ERROR);
        }
    }

    @Override
    public DiscoverArchiveFeedVO archiveFeed(List<Integer> years, int pages) {
        return loadArchive(years, pages, false);
    }

    @Override
    public DiscoverArchiveFeedVO refreshArchive(List<Integer> years, int pages) {
        DiscoverArchiveFeedVO feed = loadArchive(years, pages, true);
        if (feed.getItems().isEmpty() && feed.getError() != null) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, feed.getError());
        }
        return feed;
    }

    /**
     * 按年份和页数读取往季番剧：每页单独缓存，新鲜时直接用，过期或强制刷新时重新抓取。
     *
     * 抓取失败时尽量退回该页的旧缓存；连旧缓存都没有的年份才算失败，
     * 并且停止继续抓这一年的后续页，避免用户等一串必然失败的请求。
     *
     * 合并后只按评分排序：老番的在追人数天然偏低，混入热度会让近年作品长期霸榜。
     */
    private DiscoverArchiveFeedVO loadArchive(List<Integer> years, int pages, boolean force) {
        List<Integer> selected = resolveYears(years);
        int pageCount = resolvePages(pages);
        int maxPages = Math.max(pageCount, DiscoverLimits.ARCHIVE_MAX_PAGES_PER_YEAR);
        LocalDateTime now = LocalDateTime.now();
        Map<Long, DiscoverAnimeVO> merged = new LinkedHashMap<>();
        List<Integer> failed = new ArrayList<>();
        boolean stale = false;
        boolean hasMore = false;
        LocalDateTime latest = null;
        for (int year : selected) {
            for (int page = 1; page <= pageCount; page++) {
                String key = archiveCacheKey(year, page);
                DiscoverCache row = cacheMapper.selectById(key);
                List<DiscoverAnimeVO> cached = row != null && hasPayload(row)
                        ? readArchivePayload(row) : null;
                boolean fresh = cached != null && row != null && !isExpired(row, now);
                List<DiscoverAnimeVO> pageItems = null;
                if (fresh && !force) {
                    pageItems = cached;
                    latest = laterOf(latest, row.getFetchedAt());
                } else {
                    try {
                        pageItems = fetchArchivePage(year, page);
                        latest = now;
                    } catch (RuntimeException e) {
                        log.warn("discover archive page failed, year={}, page={}, reason={}",
                                year, page, e.toString());
                        storeError(key, USER_ERROR);
                        if (cached != null) {
                            pageItems = cached;
                            stale = stale || !fresh;
                            latest = laterOf(latest, row == null ? null : row.getFetchedAt());
                        } else if (page == 1) {
                            failed.add(year);
                            break;
                        } else {
                            break;
                        }
                    }
                }
                if (pageItems == null) {
                    break;
                }
                mergeArchiveItems(merged, pageItems);
                if (pageItems.size() < AnimeArchiveService.PAGE_SIZE) {
                    // 这一页不足整页，说明该年已经没有更多条目
                    break;
                }
                if (page == pageCount && pageCount < maxPages) {
                    hasMore = true;
                }
            }
        }
        List<DiscoverAnimeVO> items = applyCoverMirror(rankArchive(merged.values()));
        return DiscoverArchiveFeedVO.builder()
                .updatedAt(latest == null ? null : latest.toString())
                .stale(stale)
                .error(archiveError(items, failed))
                .items(items)
                .pages(pageCount)
                .hasMore(hasMore)
                .failedYears(List.copyOf(failed))
                .availableYears(availableYears())
                .build();
    }

    private List<DiscoverAnimeVO> fetchArchivePage(int year, int page) {
        List<ArchiveItem> fetched = animeArchiveService.fetchPage(year, page);
        List<DiscoverAnimeVO> items = fetched.stream().map(this::toVo).toList();
        saveCache(archiveCacheKey(year, page), JsonUtils.toJson(items),
                DiscoverLimits.ARCHIVE_CACHE_TTL_SECONDS);
        return items;
    }

    /**
     * 页数限制在「1 到每年上限」之间；非法值退回首次加载的页数。
     */
    private int resolvePages(int pages) {
        int max = Math.max(1, DiscoverLimits.ARCHIVE_MAX_PAGES_PER_YEAR);
        if (pages <= 0) {
            return Math.min(max, Math.max(1, DiscoverLimits.ARCHIVE_INITIAL_PAGES));
        }
        return Math.min(max, pages);
    }

    /**
     * 允许的年份范围是「最早年份」到「去年」。
     *
     * 当前年份仍在放送表里，放进往季会和「本季热门」重复；越界年份直接忽略，
     * 全都非法时退回上一年，保证页面始终有内容可加载。
     */
    private List<Integer> resolveYears(List<Integer> years) {
        int maxYear = LocalDate.now().getYear() - 1;
        int minYear = Math.min(DiscoverLimits.ARCHIVE_MIN_YEAR, maxYear);
        LinkedHashSet<Integer> selected = new LinkedHashSet<>();
        if (years != null) {
            for (Integer year : years) {
                if (year != null && year >= minYear && year <= maxYear) {
                    selected.add(year);
                }
            }
        }
        if (selected.isEmpty()) {
            selected.add(maxYear);
        }
        List<Integer> ordered = new ArrayList<>(selected);
        ordered.sort(Comparator.reverseOrder());
        return List.copyOf(ordered);
    }

    private List<Integer> availableYears() {
        int maxYear = LocalDate.now().getYear() - 1;
        int minYear = Math.min(DiscoverLimits.ARCHIVE_MIN_YEAR, maxYear);
        List<Integer> years = new ArrayList<>(maxYear - minYear + 1);
        for (int year = maxYear; year >= minYear; year--) {
            years.add(year);
        }
        return List.copyOf(years);
    }

    private void mergeArchiveItems(Map<Long, DiscoverAnimeVO> target, List<DiscoverAnimeVO> items) {
        for (DiscoverAnimeVO item : items) {
            if (item != null && item.getBangumiId() != null) {
                target.putIfAbsent(item.getBangumiId(), item);
            }
        }
    }

    /**
     * 往季排序：贝叶斯加权分，避免低人数的高分作品霸榜。
     *
     * 公式为（人数 × 评分 + m × 先验分）/（人数 + m）。人数远大于 m 时接近原始评分；
     * 人数很少时被拉向先验分。同分再比原始评分、评分人数和 id。
     */
    private List<DiscoverAnimeVO> rankArchive(Collection<DiscoverAnimeVO> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        double priorVotes = Math.max(1, DiscoverLimits.ARCHIVE_PRIOR_VOTES);
        double priorScore = DiscoverLimits.ARCHIVE_PRIOR_SCORE;
        return items.stream()
                .sorted((left, right) -> {
                    int byWeight = Double.compare(
                            weightedScore(right, priorVotes, priorScore),
                            weightedScore(left, priorVotes, priorScore));
                    if (byWeight != 0) {
                        return byWeight;
                    }
                    int byScore = Double.compare(right.getScore(), left.getScore());
                    if (byScore != 0) {
                        return byScore;
                    }
                    int byRated = Integer.compare(right.getRated(), left.getRated());
                    if (byRated != 0) {
                        return byRated;
                    }
                    return Long.compare(right.getBangumiId(), left.getBangumiId());
                })
                .toList();
    }

    private static double weightedScore(DiscoverAnimeVO item, double priorVotes,
                                        double priorScore) {
        int votes = Math.max(0, item.getRated());
        return (votes * item.getScore() + priorVotes * priorScore) / (votes + priorVotes);
    }

    private String archiveError(List<DiscoverAnimeVO> items, List<Integer> failed) {
        if (failed.isEmpty()) {
            return null;
        }
        if (items.isEmpty()) {
            return USER_ERROR;
        }
        String years = String.join("、", failed.stream().map(String::valueOf).toList());
        return years + " 年没有获取到，其它年份已经显示。";
    }

    private String archiveCacheKey(int year, int page) {
        return ARCHIVE_CACHE_PREFIX + year + ":p" + page + ARCHIVE_CACHE_SUFFIX;
    }

    /**
     * 缓存里存的是官方封面地址，返回给前端前再换到镜像。
     *
     * 这样切换镜像不用清缓存，旧缓存里的官方地址会按当前配置重新解析。
     */
    private List<DiscoverAnimeVO> applyCoverMirror(List<DiscoverAnimeVO> items) {
        if (items == null || items.isEmpty() || !endpointResolver.mirrorEnabled()) {
            return items;
        }
        for (DiscoverAnimeVO item : items) {
            item.setCoverUrl(endpointResolver.resolveCover(item.getCoverUrl()));
        }
        return items;
    }

    private DiscoverAnimeFeedVO applyCoverMirror(DiscoverAnimeFeedVO feed) {
        if (!endpointResolver.mirrorEnabled() || feed == null) {
            return feed;
        }
        if (feed.getWeek() != null) {
            for (DiscoverDayVO day : feed.getWeek()) {
                if (day != null) {
                    applyCoverMirror(day.getItems());
                }
            }
        }
        applyCoverMirror(feed.getHot());
        return feed;
    }

    private List<DiscoverAnimeVO> readArchivePayload(DiscoverCache row) {
        try {
            return JsonUtils.fromJson(row.getPayloadJson(),
                    new TypeReference<List<DiscoverAnimeVO>>() { });
        } catch (RuntimeException e) {
            log.warn("discover archive cache payload broken, reason={}",
                    e.getClass().getSimpleName());
            return null;
        }
    }

    private static LocalDateTime laterOf(LocalDateTime left, LocalDateTime right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        return right.isAfter(left) ? right : left;
    }

    @Override
    public void refreshIfExpired() {
        if (!properties.isEnabled()) {
            return;
        }
        refreshAnimeIfExpired();
        refreshDramaIfExpired();
    }

    private void refreshAnimeIfExpired() {
        DiscoverCache row = cacheMapper.selectById(ANIME_CACHE_KEY);
        if (row != null && hasPayload(row) && !isExpired(row, LocalDateTime.now())) {
            return;
        }
        try {
            fetchAndStore();
            log.info("discover anime cache refreshed");
        } catch (RuntimeException e) {
            log.warn("discover anime background refresh failed, reason={}", e.toString());
            storeError(ANIME_CACHE_KEY, USER_ERROR);
        }
    }

    /**
     * 影视缓存独立刷新：番剧接口失败时，影视仍有机会更新成功。
     */
    private void refreshDramaIfExpired() {
        DiscoverCache row = cacheMapper.selectById(DRAMA_CACHE_KEY);
        if (row != null && hasPayload(row) && !isExpired(row, LocalDateTime.now())) {
            return;
        }
        try {
            fetchAndStoreDrama();
            log.info("discover drama cache refreshed");
        } catch (RuntimeException e) {
            log.warn("discover drama background refresh failed, reason={}", e.toString());
            storeError(DRAMA_CACHE_KEY, DRAMA_USER_ERROR);
        }
    }

    /**
     * 抓取并覆盖番剧缓存；成功后清空上次的错误。
     */
    private DiscoverAnimeFeedVO fetchAndStore() {
        List<CalendarDay> days = animeCalendarService.fetch();
        DiscoverAnimeFeedVO feed = buildFeed(days);
        // 缓存存官方封面地址，返回给前端前再按当前镜像配置替换
        saveCache(ANIME_CACHE_KEY, JsonUtils.toJson(feed), DiscoverLimits.CACHE_TTL_SECONDS);
        return applyCoverMirror(feed);
    }

    /**
     * 抓取并覆盖影视缓存。影视更新比番剧频繁，单独用更短的有效期。
     */
    private DiscoverDramaFeedVO fetchAndStoreDrama() {
        List<DramaItem> items = dramaUpdateService.fetch();
        DiscoverDramaFeedVO feed = DiscoverDramaFeedVO.builder()
                .updatedAt(LocalDateTime.now().toString())
                .stale(false)
                .items(items.stream().map(this::toDramaVo).toList())
                .build();
        saveCache(DRAMA_CACHE_KEY, JsonUtils.toJson(feed), DiscoverLimits.DRAMA_CACHE_TTL_SECONDS);
        return feed;
    }

    private void saveCache(String cacheKey, String payload, long ttlSeconds) {
        LocalDateTime now = LocalDateTime.now();
        DiscoverCache row = new DiscoverCache();
        row.setCacheKey(cacheKey);
        row.setPayloadJson(payload);
        row.setFetchedAt(now);
        row.setExpiresAt(now.plusSeconds(Math.max(60, ttlSeconds)));
        // MyBatis-Plus 默认忽略 null 字段，这里用空串确保刷新成功后能清掉上一次的错误
        row.setLastError("");
        DiscoverCache existing = cacheMapper.selectById(cacheKey);
        if (existing == null) {
            try {
                cacheMapper.insert(row);
            } catch (DuplicateKeyException e) {
                // 并发首次抓取：另一条线程已插入，改为覆盖即可
                cacheMapper.updateById(row);
            }
        } else {
            cacheMapper.updateById(row);
        }
    }

    private void storeError(String cacheKey, String message) {
        DiscoverCache row = cacheMapper.selectById(cacheKey);
        if (row == null) {
            row = new DiscoverCache();
            row.setCacheKey(cacheKey);
            row.setPayloadJson("");
            row.setLastError(message);
            try {
                cacheMapper.insert(row);
            } catch (DuplicateKeyException e) {
                // 另一个线程刚插入，重读后补错误信息
                DiscoverCache latest = cacheMapper.selectById(cacheKey);
                if (latest != null) {
                    latest.setLastError(message);
                    cacheMapper.updateById(latest);
                }
            }
            return;
        }
        row.setLastError(message);
        cacheMapper.updateById(row);
    }

    private DiscoverAnimeFeedVO buildFeed(List<CalendarDay> days) {
        Map<Integer, DiscoverDayVO> byWeekday = new LinkedHashMap<>();
        Map<Long, CalendarItem> all = new LinkedHashMap<>();
        for (CalendarDay day : days) {
            List<DiscoverAnimeVO> items = new ArrayList<>();
            for (CalendarItem item : day.items()) {
                items.add(toVo(item));
                all.putIfAbsent(item.bangumiId(), item);
            }
            byWeekday.put(day.weekday(), DiscoverDayVO.builder()
                    .weekday(day.weekday()).items(items).build());
        }
        // 外部接口缺星期时也要补齐七天，前端不必处理“只有几天”的异常结构
        List<DiscoverDayVO> week = new ArrayList<>(7);
        for (int weekday = 1; weekday <= 7; weekday++) {
            week.add(byWeekday.getOrDefault(weekday, DiscoverDayVO.builder()
                    .weekday(weekday).items(List.of()).build()));
        }
        return DiscoverAnimeFeedVO.builder()
                .updatedAt(LocalDateTime.now().toString())
                .stale(false)
                .week(week)
                .hot(rankHot(new ArrayList<>(all.values()), DiscoverLimits.HOT_SIZE))
                .build();
    }

    /**
     * 评分与在追人数各自归一化后取平均。
     *
     * 没有评分的条目用本季评分中位数补，避免新番因为样本少直接垫底；
     * 在追人数先取对数，否则头部作品会把其余条目压成一条直线。
     */
    List<DiscoverAnimeVO> rankHot(List<CalendarItem> items, int size) {
        if (items == null || items.isEmpty() || size <= 0) {
            return List.of();
        }
        List<Double> positiveScores = items.stream()
                .map(CalendarItem::score)
                .filter(score -> score > 0)
                .sorted()
                .toList();
        double fallbackScore = positiveScores.isEmpty()
                ? 0 : positiveScores.get(positiveScores.size() / 2);
        double minScore = Double.MAX_VALUE;
        double maxScore = -Double.MAX_VALUE;
        double minDoing = Double.MAX_VALUE;
        double maxDoing = -Double.MAX_VALUE;
        List<Double> scores = new ArrayList<>(items.size());
        List<Double> doings = new ArrayList<>(items.size());
        for (CalendarItem item : items) {
            double score = item.score() > 0 ? item.score() : fallbackScore;
            double doing = Math.log1p(Math.max(item.doing(), 0));
            scores.add(score);
            doings.add(doing);
            minScore = Math.min(minScore, score);
            maxScore = Math.max(maxScore, score);
            minDoing = Math.min(minDoing, doing);
            maxDoing = Math.max(maxDoing, doing);
        }
        List<Ranked> ranked = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            double scoreNorm = normalize(scores.get(i), minScore, maxScore);
            double doingNorm = normalize(doings.get(i), minDoing, maxDoing);
            ranked.add(new Ranked(items.get(i), (scoreNorm + doingNorm) / 2));
        }
        ranked.sort((left, right) -> {
            int byWeight = Double.compare(right.weight(), left.weight());
            if (byWeight != 0) {
                return byWeight;
            }
            int byDoing = Integer.compare(right.item().doing(), left.item().doing());
            if (byDoing != 0) {
                return byDoing;
            }
            return Long.compare(left.item().bangumiId(), right.item().bangumiId());
        });
        return ranked.stream()
                .limit(size)
                .map(item -> toVo(item.item()))
                .toList();
    }

    private static double normalize(double value, double min, double max) {
        if (max - min < 1e-9) {
            // 整季完全没有区分度时给中间值，避免除零和“随机第一名”
            return 0.5;
        }
        return (value - min) / (max - min);
    }

    private DiscoverAnimeVO toVo(CalendarItem item) {
        String title = item.nameCn() == null || item.nameCn().isBlank()
                ? item.name() : item.nameCn();
        TagGroups tags = AnimeTagCategories.split(item.tags());
        return DiscoverAnimeVO.builder()
                .bangumiId(item.bangumiId())
                .title(title)
                .originalTitle(item.name())
                // 封面由 Flutter 直接加载：桌面端已把系统代理装进 HttpOverrides，
                // 后端转发图床反而会因为 java.net.http 的 TLS 指纹被拒
                .coverUrl(item.coverUrl())
                .score(item.score())
                .doing(item.doing())
                .airDate(item.airDate())
                .totalEpisodes(item.totalEpisodes())
                .genres(tags.genres())
                .sources(tags.sources())
                .regions(tags.regions())
                .detailUrl("https://bgm.tv/subject/" + item.bangumiId())
                .build();
    }

    private DiscoverAnimeVO toVo(ArchiveItem item) {
        String title = item.nameCn() == null || item.nameCn().isBlank()
                ? item.name() : item.nameCn();
        TagGroups tags = AnimeTagCategories.split(item.tags());
        return DiscoverAnimeVO.builder()
                .bangumiId(item.bangumiId())
                .title(title)
                .originalTitle(item.name())
                .coverUrl(item.coverUrl())
                .score(item.score())
                .doing(item.doing())
                .rated(item.rated())
                .airDate(item.airDate())
                .totalEpisodes(item.totalEpisodes())
                .genres(tags.genres())
                .sources(tags.sources())
                .regions(tags.regions())
                .detailUrl("https://bgm.tv/subject/" + item.bangumiId())
                .build();
    }

    private DiscoverAnimeFeedVO readPayload(DiscoverCache row) {
        try {
            return JsonUtils.fromJson(row.getPayloadJson(), DiscoverAnimeFeedVO.class);
        } catch (RuntimeException e) {
            log.warn("discover cache payload broken, reason={}", e.getClass().getSimpleName());
            return null;
        }
    }

    private DiscoverDramaFeedVO readDramaPayload(DiscoverCache row) {
        try {
            return JsonUtils.fromJson(row.getPayloadJson(), DiscoverDramaFeedVO.class);
        } catch (RuntimeException e) {
            log.warn("discover drama cache payload broken, reason={}", e.getClass().getSimpleName());
            return null;
        }
    }

    private DiscoverDramaVO toDramaVo(DramaItem item) {
        return DiscoverDramaVO.builder()
                .vodId(item.vodId())
                .title(item.title())
                .originalTitle(item.originalTitle())
                .coverUrl(item.coverUrl())
                .category(item.category())
                .typeName(item.typeName())
                .remarks(item.remarks())
                .year(item.year())
                .area(item.area())
                .updatedAt(item.updatedAt())
                // 详情继续走同一套资源站接口，播放线路由现有脚本解析
                .detailUrl("https://cj.ffzyapi.com/api.php/provide/vod/?ac=detail&ids=" + item.vodId())
                .build();
    }

    private DiscoverAnimeFeedVO attachUserData(DiscoverAnimeFeedVO feed) {
        feed.setContinueWatching(loadContinueWatching());
        feed.setWatchingKeys(loadWatchingKeys());
        return feed;
    }

    private List<WatchProgressVO> loadContinueWatching() {
        IPage<WatchProgressVO> page = watchProgressService.page(1, 20);
        if (page == null || page.getRecords() == null) {
            return List.of();
        }
        return page.getRecords().stream()
                .filter(Objects::nonNull)
                .filter(item -> "anime".equals(item.getContentType()))
                .limit(CONTINUE_LIMIT)
                .toList();
    }

    private List<String> loadWatchingKeys() {
        IPage<FavoriteItem> page = favoriteService.listMyFavorites(
                "anime", "watching", 1, WATCHING_LIMIT);
        if (page == null || page.getRecords() == null) {
            return List.of();
        }
        return page.getRecords().stream()
                .filter(Objects::nonNull)
                .map(FavoriteItem::getContentKey)
                .filter(key -> key != null && !key.isBlank())
                .distinct()
                .toList();
    }

    private DiscoverAnimeFeedVO emptyFeed(String error) {
        return DiscoverAnimeFeedVO.builder()
                .stale(true)
                .error(error)
                .week(List.of())
                .hot(List.of())
                .build();
    }

    private DiscoverDramaFeedVO emptyDramaFeed(String error) {
        return DiscoverDramaFeedVO.builder()
                .stale(true)
                .error(error)
                .items(List.of())
                .build();
    }

    private boolean hasPayload(DiscoverCache row) {
        return row.getPayloadJson() != null && !row.getPayloadJson().isBlank();
    }

    private boolean isExpired(DiscoverCache row, LocalDateTime now) {
        return row.getExpiresAt() == null || !row.getExpiresAt().isAfter(now);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private record Ranked(CalendarItem item, double weight) {
    }
}
