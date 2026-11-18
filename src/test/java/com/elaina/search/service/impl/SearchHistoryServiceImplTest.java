package com.elaina.search.service.impl;
import com.elaina.search.service.impl.personal.SearchHistoryServiceImpl;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.config.search.SearchProperties;
import com.elaina.search.manager.SensitiveWordManager;
import com.elaina.search.mapper.personal.SearchHistoryMapper;
import com.elaina.search.model.entity.personal.SearchHistory;
import com.elaina.search.model.vo.search.HotKeywordVO;
import com.elaina.search.model.vo.search.SearchHistoryVO;
import com.elaina.search.service.personal.TasteProfileService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 搜索历史服务测试：记录去重、归属校验、热词聚合
 *
 * @author elaina
 */
class SearchHistoryServiceImplTest {

    private SearchHistoryMapper mapper;

    private SearchProperties properties;

    private TasteProfileService tasteProfileService;

    private SearchHistoryServiceImpl service;

    @BeforeEach
    void setUp() {
        mapper = mock(SearchHistoryMapper.class);
        properties = new SearchProperties();
        tasteProfileService = mock(TasteProfileService.class);
        service = new SearchHistoryServiceImpl(mapper, new SensitiveWordManager(),
                properties, tasteProfileService);
    }

    @Test
    @DisplayName("匿名用户与空关键词不记录")
    void should_ignore_anonymous_or_blank() {
        service.record(null, "java");
        service.record(1L, "   ");
        verifyNoInteractions(mapper);
    }

    @Test
    @DisplayName("登录用户搜索按去重 upsert 记录，超长关键词截断，并裁剪超出上限的旧记录")
    void should_record_with_normalized_keyword() {
        String longKeyword = "a".repeat(150);
        service.record(1L, "  " + longKeyword + "  ");
        verify(mapper).upsert(eq(1L), eq("a".repeat(100)));
        verify(tasteProfileService).recordSearchKeyword(1L, "a".repeat(100));
        verify(mapper).trim(1L, properties.getHistoryMaxPerUser());
    }

    @Test
    @DisplayName("关闭历史记录开关后不写库")
    void should_respect_disable_switch() {
        properties.setHistoryEnabled(false);
        service.record(1L, "java");
        verifyNoInteractions(mapper);
    }

    @Test
    @DisplayName("历史查询按页返回并映射为 VO")
    void should_list_my_history() {
        SearchHistory row = new SearchHistory();
        row.setId(7L);
        row.setKeyword("java");
        row.setCreateTime(LocalDateTime.now());
        row.setUpdateTime(LocalDateTime.now());
        Page<SearchHistory> page = new Page<>(1, 10);
        page.setRecords(List.of(row));
        doReturn(page).when(mapper).selectPage(any(), any());

        List<SearchHistoryVO> result = service.listMy(1L, 10);
        assertEquals(1, result.size());
        assertEquals(7L, result.get(0).id());
        assertEquals("java", result.get(0).keyword());
    }

    @Test
    @DisplayName("删除与清空都带用户归属条件")
    void should_scope_delete_by_user() {
        when(mapper.delete(any())).thenReturn(1);
        assertTrue(service.remove(1L, 9L));
        assertEquals(1, service.clear(1L));
        // 匿名用户不产生删除语句
        assertFalse(service.remove(null, 9L));
        verify(mapper, times(2)).delete(any());
    }

    @Test
    @DisplayName("热词聚合解析为关键词与次数")
    void should_parse_hot_keywords() {
        Page<Map<String, Object>> page = new Page<>(1, 8);
        page.setRecords(List.of(Map.of("keyword", "java", "cnt", 12L)));
        doReturn(page).when(mapper).selectMapsPage(any(), any());

        List<HotKeywordVO> result = service.listHot(8);
        assertEquals(1, result.size());
        assertEquals("java", result.get(0).keyword());
        assertEquals(12L, result.get(0).count());
    }

    @Test
    @DisplayName("空输入不查询相关搜索")
    void should_skip_blank_suggestion() {
        assertTrue(service.listSuggestions(1L, "  ", 6).isEmpty());
        verifyNoInteractions(mapper);
    }

    @Test
    @DisplayName("匿名用户的相关搜索只从已公开热词里筛选，不做跨用户历史查询")
    void should_suggest_from_hot_for_anonymous() {
        Page<Map<String, Object>> page = new Page<>(1, 20);
        page.setRecords(List.of(
                Map.of("keyword", "java", "cnt", 9L),
                Map.of("keyword", "javascript", "cnt", 5L),
                Map.of("keyword", "python", "cnt", 3L)));
        doReturn(page).when(mapper).selectMapsPage(any(), any());

        List<HotKeywordVO> result = service.listSuggestions(null, "java", 6);
        assertEquals(2, result.size());
        assertTrue(result.stream().allMatch(item -> item.keyword().contains("java")));
    }

    @Test
    @DisplayName("登录用户的相关搜索走本人历史查询")
    void should_suggest_from_own_history() {
        Page<Map<String, Object>> page = new Page<>(1, 6);
        page.setRecords(List.of(Map.of("keyword", "java 事务", "cnt", 2L)));
        doReturn(page).when(mapper).selectMapsPage(any(), any());

        List<HotKeywordVO> result = service.listSuggestions(1L, "java", 6);
        assertEquals(1, result.size());
        assertEquals("java 事务", result.get(0).keyword());
    }
}
