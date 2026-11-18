package com.elaina.search.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.elaina.search.exception.BusinessException;
import com.elaina.search.mapper.personal.WatchProgressMapper;
import com.elaina.search.model.dto.personal.WatchProgressSaveRequest;
import com.elaina.search.model.entity.personal.WatchProgress;
import com.elaina.search.service.impl.personal.WatchProgressServiceImpl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 观看进度：按作品幂等覆盖、越权删除防护
 *
 * @author elaina
 */
class WatchProgressServiceImplTest {

    private WatchProgressMapper mapper;

    private WatchProgressServiceImpl service;

    @BeforeEach
    void setUp() {
        mapper = mock(WatchProgressMapper.class);
        service = new WatchProgressServiceImpl(mapper);
    }

    private WatchProgressSaveRequest request(int unitIndex, int position) {
        WatchProgressSaveRequest request = new WatchProgressSaveRequest();
        request.setContentType("anime");
        request.setContentKey("https://example.com/anime/1");
        request.setTitle("测试番剧");
        request.setUnitIndex(unitIndex);
        request.setUnitTitle("第 " + unitIndex + " 集");
        request.setPositionSeconds(position);
        request.setDurationSeconds(1440);
        return request;
    }

    @Test
    @DisplayName("首次上报：插入一行进度")
    void should_insert_when_first_report() {
        when(mapper.selectOneByKey(9L, "anime", "https://example.com/anime/1")).thenReturn(null);
        service.save(9L, request(3, 125));
        ArgumentCaptor<WatchProgress> captor = ArgumentCaptor.forClass(WatchProgress.class);
        verify(mapper).insert(captor.capture());
        WatchProgress saved = captor.getValue();
        assertEquals(3, saved.getUnitIndex());
        assertEquals(125, saved.getPositionSeconds());
        verify(mapper, never()).updateById(any(WatchProgress.class));
    }

    @Test
    @DisplayName("再次上报：覆盖同一行，不新增")
    void should_update_existing_row() {
        WatchProgress existing = new WatchProgress();
        existing.setId(5L);
        existing.setUserId(9L);
        when(mapper.selectOneByKey(9L, "anime", "https://example.com/anime/1")).thenReturn(existing);
        service.save(9L, request(4, 600));
        verify(mapper, never()).insert(any(WatchProgress.class));
        ArgumentCaptor<WatchProgress> captor = ArgumentCaptor.forClass(WatchProgress.class);
        verify(mapper).updateById(captor.capture());
        assertEquals(4, captor.getValue().getUnitIndex());
        assertEquals(600, captor.getValue().getPositionSeconds());
    }

    @Test
    @DisplayName("删除他人记录：拒绝")
    void should_reject_delete_of_other_users_row() {
        WatchProgress row = new WatchProgress();
        row.setId(5L);
        row.setUserId(2L);
        when(mapper.selectById(5L)).thenReturn(row);
        assertThrows(BusinessException.class, () -> service.delete(5L, 9L));
        verify(mapper, never()).deleteById(5L);
    }

    @Test
    @DisplayName("不支持的类型：拒绝")
    void should_reject_unsupported_type() {
        WatchProgressSaveRequest request = request(1, 0);
        request.setContentType("web");
        assertThrows(BusinessException.class, () -> service.save(9L, request));
    }
}
