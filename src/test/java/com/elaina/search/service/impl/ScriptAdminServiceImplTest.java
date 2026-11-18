package com.elaina.search.service.impl;
import com.elaina.search.service.impl.script.ScriptAdminServiceImpl;

import java.util.List;

import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.entity.script.ScriptSource;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.model.enums.ScriptVisibilityEnum;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.doctor.review.ReviewVerdict;
import com.elaina.search.script.doctor.review.ScriptReviewer;
import com.elaina.search.service.script.ScriptRevisionService;
import com.elaina.search.service.script.ScriptSourceService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 脚本工坊管理端测试（A4.1 P5）：放行/驳回/复审/禁用，状态校验与热重载
 *
 * @author elaina
 */
class ScriptAdminServiceImplTest {

    private ScriptRevisionService revisionService;

    private ScriptSourceService sourceService;

    private ScriptRegistry scriptRegistry;

    private ScriptReviewer scriptReviewer;

    private ScriptAdminServiceImpl service;

    @BeforeEach
    void setUp() {
        revisionService = mock(ScriptRevisionService.class);
        sourceService = mock(ScriptSourceService.class);
        scriptRegistry = mock(ScriptRegistry.class);
        scriptReviewer = mock(ScriptReviewer.class);
        service = new ScriptAdminServiceImpl(revisionService, sourceService, scriptRegistry, scriptReviewer);
    }

    private ScriptRevision revision(ScriptRevisionStatusEnum status) {
        ScriptRevision revision = new ScriptRevision();
        revision.setId(100L);
        revision.setOwnerUserId(9L);
        revision.setScriptName("demo");
        revision.setRoundNo(1);
        revision.setStatus(status.getValue());
        revision.setContent("script-content");
        return revision;
    }

    @Test
    @DisplayName("放行公开：落 PUBLIC 源 + APPLIED + 热重载")
    void should_approve_public() {
        when(revisionService.getById(100L)).thenReturn(revision(ScriptRevisionStatusEnum.PENDING_ADMIN));
        assertTrue(service.approve(100L, 1L));
        verify(sourceService).applyRevision(any(ScriptRevision.class), eq(ScriptVisibilityEnum.PUBLIC));
        verify(revisionService).updateStatus(100L, ScriptRevisionStatusEnum.APPLIED);
        verify(scriptRegistry).reload();
    }

    @Test
    @DisplayName("放行非待审核状态：拒绝")
    void should_reject_approve_when_status_invalid() {
        when(revisionService.getById(100L)).thenReturn(revision(ScriptRevisionStatusEnum.DRAFT));
        assertThrows(BusinessException.class, () -> service.approve(100L, 1L));
    }

    @Test
    @DisplayName("驳回公开申请：转 REJECTED")
    void should_reject_public() {
        when(revisionService.getById(100L)).thenReturn(revision(ScriptRevisionStatusEnum.PENDING_ADMIN));
        assertTrue(service.reject(100L, 1L, "低质"));
        verify(revisionService).updateStatus(100L, ScriptRevisionStatusEnum.REJECTED);
    }

    @Test
    @DisplayName("AI 复审：返回结论并记录报告")
    void should_ai_review() {
        when(revisionService.getById(100L)).thenReturn(revision(ScriptRevisionStatusEnum.PENDING_ADMIN));
        when(scriptReviewer.available()).thenReturn(true);
        when(scriptReviewer.review(anyString())).thenReturn(new ReviewVerdict(true, List.of(), "m"));
        ReviewVerdict verdict = service.aiReview(100L, 1L);
        assertTrue(verdict.safe());
        verify(revisionService).update(any(ScriptRevision.class));
        verify(revisionService).appendEvent(any());
    }

    @Test
    @DisplayName("禁用源：调用禁用并热重载")
    void should_disable_source() {
        ScriptSource source = new ScriptSource();
        source.setId(7L);
        source.setScriptName("demo");
        when(sourceService.getById(7L)).thenReturn(source);
        when(sourceService.disable(7L)).thenReturn(true);
        assertTrue(service.disableSource(7L, 1L));
        verify(scriptRegistry).reload();
    }

    @Test
    @DisplayName("禁用不存在的源：拒绝")
    void should_reject_disable_missing_source() {
        when(sourceService.getById(7L)).thenReturn(null);
        assertThrows(BusinessException.class, () -> service.disableSource(7L, 1L));
        assertEquals(0, 0);
    }
}
