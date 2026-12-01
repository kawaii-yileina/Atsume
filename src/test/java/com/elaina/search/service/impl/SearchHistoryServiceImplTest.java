package com.elaina.search.service.impl;

import com.elaina.search.service.impl.personal.SearchHistoryServiceImpl;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.cache.AtsumeCacheManager;
import com.elaina.search.config.search.limits.SearchLimits;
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
import org.springframework.dao.DataIntegrityViolationException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 搜索历史服务测试：记录去重、归一化、热词聚合。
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
                properties, tasteProfileService, new AtsumeCacheManager());
    }

    @Test
    @DisplayName("空关键词不记录")
    void should_ignore_blank() {
        service.record("   ");
        verifyNoInteractions(mapper);
    }

    @Test
    @DisplayName("搜索按小时去重，超长关键词截断，并裁剪超出上限的旧记录")
    void should_record_with_normalized_keyword() {
        when(mapper.touch(anyString(), anyString(), anyString())).thenReturn(1);
        String longKeyword = "a".repeat(150);
        service.record("  " + longKeyword + "  ");
        verify(mapper).touch(eq("a".repeat(100)), anyString(), anyString());
        verify(mapper, never()).insertRow(anyString(), anyString(), anyString(), anyString());
        verify(tasteProfileService).recordSearchKeyword("a".repeat(100));
        verify(mapper).trim(SearchLimits.HISTORY_MAX_PER_USER);
    }

    @Test
    @DisplayName("同一小时没有旧记录时插入新历史")
    void should_insert_when_hour_bucket_missing() {
        when(mapper.touch(anyString(), anyString(), anyString())).thenReturn(0);
        service.record("java");
        verify(mapper).insertRow(eq("java"), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("并发插入撞唯一索引时回退为更新时间，不向搜索链路抛错")
    void should_fallback_to_touch_on_duplicate_insert() {
        when(mapper.touch(anyString(), anyString(), anyString())).thenReturn(0, 1);
        doThrow(new DataIntegrityViolationException("duplicate"))
                .when(mapper).insertRow(anyString(), anyString(), anyString(), anyString());
        service.record("java");
        verify(mapper, times(2)).touch(eq("java"), anyString(), anyString());
    }

    @Test
    @DisplayName("关闭历史记录开关后不写库")
    void should_respect_disable_switch() {
        properties.setHistoryEnabled(false);
        service.record("java");
        verifyNoInteractions(mapper);
    }

    @Test
    @DisplayName("历史查询按页返回并映射为 VO")
    void should_list_history() {
        SearchHistory row = new SearchHistory();
        row.setId(7L);
        row.setKeyword("java");
        row.setCreateTime(LocalDateTime.now());
        row.setUpdateTime(LocalDateTime.now());
        Page<SearchHistory> page = new Page<>(1, 10);
        page.setRecords(List.of(row));
        doReturn(page).when(mapper).selectPage(any(), any());

        List<SearchHistoryVO> result = service.listMy(10);
        assertEquals(1, result.size());
        assertEquals(7L, result.get(0).id());
        assertEquals("java", result.get(0).keyword());
    }

    @Test
    @DisplayName("删除与清空都作用于本机历史")
    void should_delete_and_clear() {
        when(mapper.delete(any())).thenReturn(1);
        assertTrue(service.remove(9L));
        assertEquals(1, service.clear());
        assertFalse(service.remove(null));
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
        assertTrue(service.listSuggestions("  ", 6).isEmpty());
        verifyNoInteractions(mapper);
    }

    @Test
    @DisplayName("相关搜索按前缀从本机历史聚合")
    void should_suggest_from_history() {
        Page<Map<String, Object>> page = new Page<>(1, 6);
        page.setRecords(List.of(Map.of("keyword", "java 事务", "cnt", 2L)));
        doReturn(page).when(mapper).selectMapsPage(any(), any());

        List<HotKeywordVO> result = service.listSuggestions("java", 6);
        assertEquals(1, result.size());
        assertEquals("java 事务", result.get(0).keyword());
    }
}
