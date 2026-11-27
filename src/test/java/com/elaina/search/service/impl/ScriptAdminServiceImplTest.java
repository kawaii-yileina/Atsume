package com.elaina.search.service.impl;
import com.elaina.search.service.impl.script.ScriptAdminServiceImpl;

import java.util.List;

import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.entity.script.ScriptSource;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.doctor.review.ReviewVerdict;
import com.elaina.search.script.doctor.review.ScriptReviewer;
import com.elaina.search.service.script.ScriptRevisionService;
import com.elaina.search.service.script.ScriptSourceService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 脚本工坊管理端测试：AI 复审、源禁用与热重载
 *
 * @author elaina
 */
class ScriptAdminServiceImplTest {

    private ScriptRevisionService revisionService;

    private ScriptSourceService sourceService;

    private ScriptRegistry scriptRegistry;

    private ScriptReviewer scriptReviewer;

    private TransactionTemplate transactionTemplate;

    private ScriptAdminServiceImpl service;

    @BeforeEach
    void setUp() {
        revisionService = mock(ScriptRevisionService.class);
        sourceService = mock(ScriptSourceService.class);
        scriptRegistry = mock(ScriptRegistry.class);
        scriptReviewer = mock(ScriptReviewer.class);
        transactionTemplate = mock(TransactionTemplate.class);
        // 事务模板在测试里直接执行回调，验证写到数据库的内容而不是事务行为。
        org.mockito.Mockito.doAnswer(invocation -> {
            java.util.function.Consumer<org.springframework.transaction.TransactionStatus> action =
                    invocation.getArgument(0);
            action.accept(null);
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());
        service = new ScriptAdminServiceImpl(revisionService, sourceService, scriptRegistry,
                scriptReviewer, transactionTemplate);
    }

    private ScriptRevision revision(ScriptRevisionStatusEnum status) {
        ScriptRevision revision = new ScriptRevision();
        revision.setId(100L);
        revision.setScriptName("demo");
        revision.setRoundNo(1);
        revision.setStatus(status.getValue());
        revision.setContent("script-content");
        return revision;
    }

    @Test
    @DisplayName("AI 复审：返回结论并记录报告")
    void should_ai_review() {
        when(revisionService.getById(100L)).thenReturn(revision(ScriptRevisionStatusEnum.PENDING_ADMIN));
        when(scriptReviewer.available()).thenReturn(true);
        when(scriptReviewer.review(anyString())).thenReturn(new ReviewVerdict(true, List.of(), "m"));
        ReviewVerdict verdict = service.aiReview(100L);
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
        assertTrue(service.disableSource(7L));
        verify(scriptRegistry).reload();
    }

    @Test
    @DisplayName("禁用不存在的源：拒绝")
    void should_reject_disable_missing_source() {
        when(sourceService.getById(7L)).thenReturn(null);
        assertThrows(BusinessException.class, () -> service.disableSource(7L));
        assertEquals(0, 0);
    }
}
