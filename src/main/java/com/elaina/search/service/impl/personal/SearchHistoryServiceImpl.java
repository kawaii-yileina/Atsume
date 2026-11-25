package com.elaina.search.service.impl.personal;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.config.search.SearchProperties;
import com.elaina.search.manager.SensitiveWordManager;
import com.elaina.search.mapper.personal.SearchHistoryMapper;
import com.elaina.search.model.entity.personal.SearchHistory;
import com.elaina.search.model.vo.search.HotKeywordVO;
import com.elaina.search.model.vo.search.SearchHistoryVO;
import com.elaina.search.service.personal.SearchHistoryService;
import com.elaina.search.service.personal.TasteProfileService;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * 搜索历史与热词实现。
 *
 * 热词走 Caffeine 本地缓存，避免每次打开搜索页都做一次分组统计（编码要求 §3 缓存策略）。
 *
 * @author elaina
 */
@Service
@Slf4j
public class SearchHistoryServiceImpl implements SearchHistoryService {

    private static final int KEYWORD_MAX_LENGTH = 100;

    private static final int HISTORY_LIMIT_MAX = 20;

    private static final int HOT_LIMIT_MAX = 20;

    private static final int SUGGEST_LIMIT_MAX = 10;

    private static final String CACHE_PREFIX_HOT = "hot:";

    /**
     * SQLite 与 MySQL 都能稳定解析的时间格式，避免依赖数据库各自的日期函数。
     */
    private static final DateTimeFormatter DB_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final SearchHistoryMapper searchHistoryMapper;

    private final SensitiveWordManager sensitiveWordManager;

    private final SearchProperties searchProperties;

    private final TasteProfileService tasteProfileService;

    private final Cache<String, List<HotKeywordVO>> insightCache;

    public SearchHistoryServiceImpl(SearchHistoryMapper searchHistoryMapper,
                                    SensitiveWordManager sensitiveWordManager,
                                    SearchProperties searchProperties,
                                    TasteProfileService tasteProfileService) {
        this.searchHistoryMapper = searchHistoryMapper;
        this.sensitiveWordManager = sensitiveWordManager;
        this.searchProperties = searchProperties;
        this.tasteProfileService = tasteProfileService;
        this.insightCache = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofMinutes(Math.max(1, searchProperties.getHotCacheMinutes())))
                .maximumSize(128)
                .build();
    }

    @Override
    public void record(String keyword) {
        if (!searchProperties.isHistoryEnabled()) {
            return;
        }
        String normalized = normalize(keyword);
        if (normalized.isBlank()) {
            return;
        }
        try {
            LocalDateTime now = LocalDateTime.now();
            String updateTime = DB_TIME_FORMAT.format(now);
            String hourBucket = DB_TIME_FORMAT.format(now.truncatedTo(ChronoUnit.HOURS));
            // 先更新同一小时的旧记录，没有再插入；唯一索引冲突时回到更新，兼容并发重复提交
            if (searchHistoryMapper.touch(normalized, hourBucket, updateTime) == 0) {
                try {
                    searchHistoryMapper.insertRow(normalized, hourBucket, updateTime, updateTime);
                } catch (DataIntegrityViolationException e) {
                    if (searchHistoryMapper.touch(normalized, hourBucket, updateTime) == 0) {
                        throw e;
                    }
                }
            }
            // 搜索关键词也是口味画像的显式正反馈
            tasteProfileService.recordSearchKeyword(normalized);
            // 本机只保留最近 N 条，防止无限增长
            searchHistoryMapper.trim(Math.max(1, searchProperties.getHistoryMaxPerUser()));
        } catch (RuntimeException e) {
            // 记录历史属于附加能力，失败不能影响搜索本身
            log.warn("记录搜索历史失败, reason={}", e.getClass().getSimpleName());
        }
    }

    @Override
    public List<SearchHistoryVO> listMy(int limit) {
        int safeLimit = clamp(limit, 1, HISTORY_LIMIT_MAX);
        QueryWrapper<SearchHistory> wrapper = Wrappers.<SearchHistory>query()
                .orderByDesc("update_time");
        IPage<SearchHistory> page = searchHistoryMapper.selectPage(new Page<>(1, safeLimit), wrapper);
        List<SearchHistoryVO> result = new ArrayList<>();
        for (SearchHistory item : page.getRecords()) {
            result.add(new SearchHistoryVO(item.getId(), item.getKeyword(),
                    item.getCreateTime(), item.getUpdateTime()));
        }
        return result;
    }

    @Override
    public boolean remove(Long id) {
        if (id == null) {
            return false;
        }
        return searchHistoryMapper.delete(Wrappers.<SearchHistory>query().eq("id", id)) > 0;
    }

    @Override
    public int clear() {
        return searchHistoryMapper.delete(Wrappers.<SearchHistory>query());
    }

    @Override
    public List<HotKeywordVO> listHot(int limit) {
        int safeLimit = clamp(limit, 1, HOT_LIMIT_MAX);
        String cacheKey = CACHE_PREFIX_HOT + safeLimit;
        return insightCache.get(cacheKey, key -> queryAggregated(null, safeLimit));
    }

    @Override
    public List<HotKeywordVO> listSuggestions(String prefix, int limit) {
        String normalized = normalize(prefix);
        if (normalized.isBlank()) {
            return List.of();
        }
        int safeLimit = clamp(limit, 1, SUGGEST_LIMIT_MAX);
        return queryAggregated(normalized, safeLimit);
    }

    /**
     * 聚合查询：近期窗口内按关键词分组计数。
     *
     * @param prefix 非空时只统计以该词开头的记录（前缀匹配走索引）
     */
    private List<HotKeywordVO> queryAggregated(String prefix, int limit) {
        LocalDateTime since = LocalDateTime.now().minusDays(Math.max(1, searchProperties.getHotWindowDays()));
        QueryWrapper<SearchHistory> wrapper = Wrappers.<SearchHistory>query()
                .select("keyword", "COUNT(*) AS cnt")
                .ge("update_time", since)
                .groupBy("keyword")
                .orderByDesc("cnt");
        if (prefix != null) {
            wrapper.likeRight("keyword", prefix).ne("keyword", prefix);
        }
        IPage<Map<String, Object>> page = searchHistoryMapper.selectMapsPage(new Page<>(1, limit), wrapper);
        List<HotKeywordVO> result = new ArrayList<>();
        for (Map<String, Object> row : page.getRecords()) {
            Object keyword = row.get("keyword");
            Object count = row.get("cnt");
            if (keyword == null || !(count instanceof Number number)) {
                continue;
            }
            result.add(new HotKeywordVO(String.valueOf(keyword), number.longValue()));
        }
        return List.copyOf(result);
    }

    /**
     * 搜索词落库前统一处理：去首尾空白、压缩连续空白、截断超长、敏感词替换。
     */
    private String normalize(String keyword) {
        if (keyword == null) {
            return "";
        }
        String trimmed = keyword.trim().replaceAll("\\s+", " ");
        if (trimmed.length() > KEYWORD_MAX_LENGTH) {
            trimmed = trimmed.substring(0, KEYWORD_MAX_LENGTH);
        }
        return sensitiveWordManager.desensitize(trimmed).trim();
    }

    private int clamp(int value, int min, int max) {
        return Math.min(Math.max(value, min), max);
    }
}
