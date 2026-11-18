package com.elaina.search.service.impl;
import com.elaina.search.service.impl.script.ScriptDevAppServiceImpl;

import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.dto.script.ScriptDevTaskCreateRequest;
import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.model.enums.ScriptVisibilityEnum;
import com.elaina.search.model.vo.script.ScriptDevTaskVO;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.doctor.ScriptDevTaskRunner;
import com.elaina.search.service.script.ScriptDevTaskService;
import com.elaina.search.service.script.ScriptRevisionService;
import com.elaina.search.service.script.ScriptSourceService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 脚本工坊用户侧编排测试（A4.1 P4）：任务提交、私有启用、申请公开、越权与状态校验
 *
 * @author elaina
 */
class ScriptDevAppServiceImplTest {

    private ScriptDevTaskService devTaskService;

    private ScriptRevisionService revisionService;

    private ScriptSourceService sourceService;

    private ScriptRegistry scriptRegistry;

    private ScriptDevTaskRunner devTaskRunner;

    private ScriptDevAppServiceImpl service;

    @BeforeEach
    void setUp() {
        devTaskService = mock(ScriptDevTaskService.class);
        revisionService = mock(ScriptRevisionService.class);
        sourceService = mock(ScriptSourceService.class);
        scriptRegistry = mock(ScriptRegistry.class);
        devTaskRunner = mock(ScriptDevTaskRunner.class);
        service = new ScriptDevAppServiceImpl(devTaskService, revisionService, sourceService,
                scriptRegistry, devTaskRunner);
    }

    private ScriptRevision revision(long ownerId, ScriptRevisionStatusEnum status) {
        ScriptRevision revision = new ScriptRevision();
        revision.setId(100L);
        revision.setOwnerUserId(ownerId);
        revision.setScriptName("demo");
        revision.setStatus(status.getValue());
        revision.setContent("script");
        return revision;
    }

    @Test
    @DisplayName("创建任务：落库后异步提交")
    void should_create_and_submit_task() {
        ScriptDevTask task = new ScriptDevTask();
        task.setId(5L);
        task.setTaskNo("SD1");
        when(devTaskService.createTask(anyLong(), any(), any(), any(), any())).thenReturn(task);
        when(devTaskService.toVo(task)).thenReturn(ScriptDevTaskVO.builder().taskNo("SD1").build());

        ScriptDevTaskCreateRequest request = new ScriptDevTaskCreateRequest();
        request.setTargetUrl("https://example.com");
        service.createTask(9L, request);

        verify(devTaskRunner).submit(5L);
    }

    @Test
    @DisplayName("启用私有源：落 source + 状态 APPLIED + 热重载")
    void should_apply_private_revision() {
        when(revisionService.getById(100L)).thenReturn(revision(9L, ScriptRevisionStatusEnum.READY_TO_APPLY));
        assertTrue(service.apply(9L, 100L));
        verify(sourceService).applyRevision(any(ScriptRevision.class), eq(ScriptVisibilityEnum.PRIVATE));
        verify(revisionService).updateStatus(100L, ScriptRevisionStatusEnum.APPLIED);
        verify(scriptRegistry).reload();
    }

    @Test
    @DisplayName("启用非本人修订：拒绝（水平越权）")
    void should_reject_apply_of_other_user() {
        when(revisionService.getById(100L)).thenReturn(revision(8L, ScriptRevisionStatusEnum.READY_TO_APPLY));
        assertThrows(BusinessException.class, () -> service.apply(9L, 100L));
    }

    @Test
    @DisplayName("启用状态不符：拒绝")
    void should_reject_apply_when_status_invalid() {
        when(revisionService.getById(100L)).thenReturn(revision(9L, ScriptRevisionStatusEnum.DRAFT));
        assertThrows(BusinessException.class, () -> service.apply(9L, 100L));
    }

    @Test
    @DisplayName("申请公开：转 PENDING_ADMIN")
    void should_request_public() {
        when(revisionService.getById(100L)).thenReturn(revision(9L, ScriptRevisionStatusEnum.READY_TO_APPLY));
        assertTrue(service.requestPublic(9L, 100L));
        verify(revisionService).updateStatus(100L, ScriptRevisionStatusEnum.PENDING_ADMIN);
    }

    @Test
    @DisplayName("删除已生效修订：拒绝")
    void should_reject_delete_applied() {
        when(revisionService.getById(100L)).thenReturn(revision(9L, ScriptRevisionStatusEnum.APPLIED));
        assertThrows(BusinessException.class, () -> service.deleteRevision(9L, 100L));
    }

    @Test
    @DisplayName("取消任务：委托任务服务")
    void should_cancel_task() {
        when(devTaskService.cancel(9L, 5L)).thenReturn(true);
        assertTrue(service.cancel(9L, 5L));
        verify(devTaskService).cancel(9L, 5L);
    }

    @Test
    @DisplayName("重新开始：无进行中任务时重置并异步提交")
    void should_retry_and_submit() {
        when(devTaskService.countActiveByOwner(9L)).thenReturn(0);
        when(devTaskService.retry(9L, 5L)).thenReturn(true);
        assertTrue(service.retry(9L, 5L));
        verify(devTaskRunner).submit(5L);
    }

    @Test
    @DisplayName("重新开始：已有进行中任务时拒绝且不提交")
    void should_reject_retry_when_active_exists() {
        when(devTaskService.countActiveByOwner(9L)).thenReturn(1);
        assertThrows(BusinessException.class, () -> service.retry(9L, 5L));
        verify(devTaskRunner, never()).submit(anyLong());
    }
}
