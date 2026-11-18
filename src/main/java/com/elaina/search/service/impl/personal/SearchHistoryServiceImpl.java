package com.elaina.search.service.impl.personal;

import java.time.Duration;
import java.time.LocalDateTime;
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
import org.springframework.stereotype.Service;

/**
 * 搜索历史与热词实现
 *
 * 热词走 Caffeine 本地缓存，避免每次打开搜索页都做一次分组统计（编码要求 §3 缓存策略）。
 *
 * @author elaina
 */
@Service
@Slf4j
public class SearchHistoryServiceImpl implements SearchHistoryService {

    /**
     * 历史关键词最大长度（与搜索词入参校验保持一致）
     */
    private static final int KEYWORD_MAX_LENGTH = 100;

    /**
     * 我的历史单次最多返回条数
     */
    private static final int HISTORY_LIMIT_MAX = 20;

    /**
     * 热词单次最多返回条数
     */
    private static final int HOT_LIMIT_MAX = 20;

    /**
     * 相关搜索单次最多返回条数
     */
    private static final int SUGGEST_LIMIT_MAX = 10;

    private static final String CACHE_PREFIX_HOT = "hot:";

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
    public void record(Long userId, String keyword) {
        if (userId == null || !searchProperties.isHistoryEnabled()) {
            return;
        }
        String normalized = normalize(keyword);
        if (normalized.isBlank()) {
            return;
        }
        try {
            searchHistoryMapper.upsert(userId, normalized);
            // 搜索关键词也是口味画像的显式正反馈
            tasteProfileService.recordSearchKeyword(userId, normalized);
            // 每用户只保留最近 N 条，防止账号无限增长
            searchHistoryMapper.trim(userId, Math.max(1, searchProperties.getHistoryMaxPerUser()));
        } catch (RuntimeException e) {
            // 记录历史属于附加能力，失败不能影响搜索本身
            log.warn("记录搜索历史失败, reason={}", e.getClass().getSimpleName());
        }
    }

    @Override
    public List<SearchHistoryVO> listMy(Long userId, int limit) {
        if (userId == null) {
            return List.of();
        }
        int safeLimit = clamp(limit, 1, HISTORY_LIMIT_MAX);
        QueryWrapper<SearchHistory> wrapper = Wrappers.<SearchHistory>query()
                .eq("user_id", userId)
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
    public boolean remove(Long userId, Long id) {
        if (userId == null || id == null) {
            return false;
        }
        // 归属条件直接进 SQL：水平越权在服务层拦截（编码要求 §6.1）
        int rows = searchHistoryMapper.delete(Wrappers.<SearchHistory>query()
                .eq("id", id)
                .eq("user_id", userId));
        return rows > 0;
    }

    @Override
    public int clear(Long userId) {
        if (userId == null) {
            return 0;
        }
        return searchHistoryMapper.delete(Wrappers.<SearchHistory>query().eq("user_id", userId));
    }

    @Override
    public List<HotKeywordVO> listHot(int limit) {
        int safeLimit = clamp(limit, 1, HOT_LIMIT_MAX);
        String cacheKey = CACHE_PREFIX_HOT + safeLimit;
        return insightCache.get(cacheKey, key -> queryAggregated(null, null, safeLimit));
    }

    @Override
    public List<HotKeywordVO> listSuggestions(Long userId, String prefix, int limit) {
        String normalized = normalize(prefix);
        if (normalized.isBlank()) {
            return List.of();
        }
        int safeLimit = clamp(limit, 1, SUGGEST_LIMIT_MAX);
        if (userId != null) {
            // 登录用户：只查本人历史，按前缀匹配（命中 uk_search_history 索引）
            return queryAggregated(normalized, userId, safeLimit);
        }
        // 匿名用户：热词本身已公开，只在热词结果里做包含筛选，不新增跨用户查询
        return listHot(HOT_LIMIT_MAX).stream()
                .filter(item -> item.keyword().contains(normalized))
                .limit(safeLimit)
                .toList();
    }

    /**
     * 聚合查询：近期窗口内按关键词分组计数
     *
     * @param prefix 非空时只统计以该词开头的记录（前缀匹配走索引）
     * @param userId 非空时只统计该用户自己的记录
     */
    private List<HotKeywordVO> queryAggregated(String prefix, Long userId, int limit) {
        LocalDateTime since = LocalDateTime.now().minusDays(Math.max(1, searchProperties.getHotWindowDays()));
        QueryWrapper<SearchHistory> wrapper = Wrappers.<SearchHistory>query()
                .select("keyword", "COUNT(*) AS cnt")
                .ge("update_time", since)
                .groupBy("keyword")
                .orderByDesc("cnt");
        if (userId != null) {
            wrapper.eq("user_id", userId);
        }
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
     * 搜索词落库前统一处理：去首尾空白、压缩连续空白、截断超长、敏感词替换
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
