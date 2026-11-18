package com.elaina.search.service.impl;
import com.elaina.search.service.impl.personal.DiscoveryServiceImpl;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.mapper.personal.DiscoveryItemMapper;
import com.elaina.search.model.entity.personal.DiscoveryItem;
import com.elaina.search.service.personal.TasteProfileService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 发掘池服务测试：候选入池去重、反馈回写画像、管理端下架/恢复、越权防护
 *
 * @author elaina
 */
class DiscoveryServiceImplTest {

    private DiscoveryItemMapper mapper;

    private TasteProfileService tasteProfileService;

    private DiscoveryServiceImpl service;

    @BeforeEach
    void setUp() {
        mapper = mock(DiscoveryItemMapper.class);
        tasteProfileService = mock(TasteProfileService.class);
        service = new DiscoveryServiceImpl(mapper, tasteProfileService);
    }

    private static DiscoveryItem item(long id, Long userId, String status, String tagsJson, String keyword) {
        DiscoveryItem item = new DiscoveryItem();
        item.setId(id);
        item.setUserId(userId);
        item.setStatus(status);
        item.setTagsJson(tagsJson);
        item.setSourceKeyword(keyword);
        item.setSearchType("album");
        item.setContentKey("https://example.com/" + id);
        return item;
    }

    @Test
    @DisplayName("候选入池：唯一键冲突静默跳过，返回实际新增数")
    void should_deduplicate_candidates() {
        when(mapper.insert(any(DiscoveryItem.class)))
                .thenReturn(1)
                .thenThrow(new org.springframework.dao.DuplicateKeyException("dup"));

        DiscoveryItem a = item(0, null, "pending", "[\"tag1\"]", "elaina");
        DiscoveryItem b = item(0, null, "pending", "[]", "elaina");
        int inserted = service.saveCandidates(9L, List.of(a, b), "elaina");

        assertEquals(1, inserted);
        assertEquals(9L, a.getUserId());
        assertEquals("elaina", a.getSourceKeyword());
        assertEquals("pending", a.getStatus());
    }

    @Test
    @DisplayName("like 反馈：条目标签正强化入画像并更新状态")
    void should_feedback_like() {
        DiscoveryItem item = item(7L, 9L, "pending", "[\"elaina\",\"cosplay\"]", "elaina");
        when(mapper.selectById(7L)).thenReturn(item);
        when(mapper.updateById(any(DiscoveryItem.class))).thenReturn(1);

        assertTrue(service.feedback(9L, 7L, "like"));
        verify(tasteProfileService).recordFavoriteTags(9L, List.of("elaina", "cosplay"));
        verify(tasteProfileService).recordSearchKeyword(9L, "elaina");

        ArgumentCaptor<DiscoveryItem> captor = ArgumentCaptor.forClass(DiscoveryItem.class);
        verify(mapper).updateById(captor.capture());
        assertEquals("liked", captor.getValue().getStatus());
    }

    @Test
    @DisplayName("dislike 反馈：负反馈弱化标签与来源关键词")
    void should_feedback_dislike() {
        DiscoveryItem item = item(7L, 9L, "pending", "[\"elaina\"]", "cosplay");
        when(mapper.selectById(7L)).thenReturn(item);
        when(mapper.updateById(any(DiscoveryItem.class))).thenReturn(1);

        assertTrue(service.feedback(9L, 7L, "dislike"));
        verify(tasteProfileService).recordDislikeKeywords(9L, List.of("elaina", "cosplay"));
    }

    @Test
    @DisplayName("越权防护：不能反馈他人的发掘内容")
    void should_reject_feedback_on_others_item() {
        DiscoveryItem item = item(7L, 1L, "pending", "[]", "x");
        when(mapper.selectById(7L)).thenReturn(item);
        assertThrows(BusinessException.class, () -> service.feedback(9L, 7L, "like"));
    }

    @Test
    @DisplayName("管理端下架/恢复：状态切换正确")
    void should_moderate() {
        DiscoveryItem item = item(7L, 9L, "pending", "[]", "x");
        when(mapper.selectById(7L)).thenReturn(item);
        when(mapper.updateById(any(DiscoveryItem.class))).thenReturn(1);

        assertTrue(service.moderate(7L, true));
        ArgumentCaptor<DiscoveryItem> captor = ArgumentCaptor.forClass(DiscoveryItem.class);
        verify(mapper).updateById(captor.capture());
        assertEquals("removed", captor.getValue().getStatus());

        // 恢复：重置桩后再次校验状态
        org.mockito.Mockito.reset(mapper);
        when(mapper.selectById(7L)).thenReturn(item);
        when(mapper.updateById(any(DiscoveryItem.class))).thenReturn(1);
        assertTrue(service.moderate(7L, false));
        ArgumentCaptor<DiscoveryItem> restoreCaptor = ArgumentCaptor.forClass(DiscoveryItem.class);
        verify(mapper).updateById(restoreCaptor.capture());
        assertEquals("pending", restoreCaptor.getValue().getStatus());
    }

    @Test
    @DisplayName("管理端分页：状态过滤参数透传")
    void should_admin_page_with_status_filter() {
        when(mapper.selectPage(any(), any())).thenReturn(new Page<>(1, 10));
        service.adminPage(1, 10, "pending");
        verify(mapper).selectPage(any(), any());
    }
}
