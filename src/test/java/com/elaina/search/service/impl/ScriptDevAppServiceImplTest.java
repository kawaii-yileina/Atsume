package com.elaina.search.service.impl;

import com.elaina.search.service.impl.script.ScriptDevAppServiceImpl;

import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.dto.script.ScriptDevTaskCreateRequest;
import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.entity.script.ScriptRevisionEvent;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.model.vo.script.ScriptDevTaskVO;
import com.elaina.search.model.vo.script.timeline.ScriptTaskTimelineVO;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.doctor.ScriptDevTaskRunner;
import com.elaina.search.script.doctor.pipeline.graph.ScriptPipelineNodeId;
import com.elaina.search.service.script.ScriptDevTaskService;
import com.elaina.search.service.script.ScriptRevisionService;
import com.elaina.search.service.script.ScriptSourceService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 脚本工坊用户侧编排测试：任务提交、脚本启用与状态校验。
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

    private ScriptRevision revision(ScriptRevisionStatusEnum status) {
        ScriptRevision revision = new ScriptRevision();
        revision.setId(100L);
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
        when(devTaskService.createTask(any(), any(), any(), any())).thenReturn(task);
        when(devTaskService.toVo(task)).thenReturn(ScriptDevTaskVO.builder().taskNo("SD1").build());

        ScriptDevTaskCreateRequest request = new ScriptDevTaskCreateRequest();
        request.setTargetUrl("https://example.com");
        service.createTask(request);

        verify(devTaskRunner).submit(5L);
    }

    @Test
    @DisplayName("启用脚本源：落 source + 状态 APPLIED + 热重载")
    void should_apply_revision() {
        when(revisionService.getById(100L)).thenReturn(revision(ScriptRevisionStatusEnum.READY_TO_APPLY));
        assertTrue(service.apply(100L));
        verify(sourceService).applyRevision(any(ScriptRevision.class));
        verify(revisionService).updateStatus(100L, ScriptRevisionStatusEnum.APPLIED);
        verify(scriptRegistry).reload();
    }

    @Test
    @DisplayName("启用状态不符：拒绝")
    void should_reject_apply_when_status_invalid() {
        when(revisionService.getById(100L)).thenReturn(revision(ScriptRevisionStatusEnum.DRAFT));
        assertThrows(BusinessException.class, () -> service.apply(100L));
    }

    @Test
    @DisplayName("删除已生效修订：拒绝")
    void should_reject_delete_applied() {
        when(revisionService.getById(100L)).thenReturn(revision(ScriptRevisionStatusEnum.APPLIED));
        assertThrows(BusinessException.class, () -> service.deleteRevision(100L));
    }

    @Test
    @DisplayName("取消任务：委托任务服务")
    void should_cancel_task() {
        when(devTaskService.cancel(5L)).thenReturn(true);
        assertTrue(service.cancel(5L));
        verify(devTaskService).cancel(5L);
    }

    @Test
    @DisplayName("重新开始：无进行中任务时重置并异步提交")
    void should_retry_and_submit() {
        when(devTaskService.countActive()).thenReturn(0);
        when(devTaskService.retry(5L)).thenReturn(true);
        assertTrue(service.retry(5L));
        verify(devTaskRunner).submit(5L);
    }

    @Test
    @DisplayName("重新开始：已有进行中任务时拒绝且不提交")
    void should_reject_retry_when_active_exists() {
        when(devTaskService.countActive()).thenReturn(1);
        assertThrows(BusinessException.class, () -> service.retry(5L));
        verify(devTaskRunner, never()).submit(anyLong());
    }

    @Test
    @DisplayName("失败任务带续跑点：结论说明从哪个节点继续，并复用原轮次脚本")
    void should_build_timeline_with_resume_point() {
        ScriptDevTask task = new ScriptDevTask();
        task.setId(6L);
        task.setTaskNo("SD2");
        task.setStatus("FAILED");
        task.setStage("FAILED");
        task.setRoundNo(4);
        task.setErrorMessage("模型暂时不可用：HTTP 429");
        task.setResumeNode("AI_REVIEW");
        task.setResumeRevisionId(104L);
        when(devTaskService.getById(6L)).thenReturn(task);

        ScriptRevision revision = revision(ScriptRevisionStatusEnum.FAILED);
        revision.setTaskId(6L);
        revision.setId(104L);
        revision.setRoundNo(4);
        when(revisionService.listByTask(6L)).thenReturn(java.util.List.of(revision));

        ScriptTaskTimelineVO timeline = service.getTaskTimeline(6L);

        assertEquals("FAILED", timeline.getConclusionCode());
        assertTrue(timeline.getConclusionText().contains("安全审核"));
        assertTrue(timeline.getNextAction().contains("不会重新生成"));
        assertEquals("AI_REVIEW", timeline.getResumeNode());
        assertEquals("安全审核", timeline.getResumeNodeText());
        assertEquals(4, timeline.getResumeRoundNo());
    }

    @Test
    @DisplayName("续跑中的任务：结论明确写着正在续跑")
    void should_build_timeline_while_resuming() {
        ScriptDevTask task = new ScriptDevTask();
        task.setId(7L);
        task.setTaskNo("SD3");
        task.setStatus("RUNNING");
        task.setStage("AI_REVIEW");
        task.setRoundNo(4);
        task.setResumeNode("AI_REVIEW");
        task.setResumeRevisionId(105L);
        when(devTaskService.getById(7L)).thenReturn(task);

        ScriptRevision revision = revision(ScriptRevisionStatusEnum.DRAFT);
        revision.setTaskId(7L);
        revision.setId(105L);
        revision.setRoundNo(4);
        when(revisionService.listByTask(7L)).thenReturn(java.util.List.of(revision));

        ScriptTaskTimelineVO timeline = service.getTaskTimeline(7L);

        assertEquals("RUNNING", timeline.getConclusionCode());
        assertEquals("正在续跑", timeline.getConclusionText());
        assertTrue(timeline.getNextAction().contains("不会重新生成"));
    }

    @Test
    @DisplayName("任务时间线：分页未验证时给出可启用但有警告的结论，并带上每轮事件")
    void should_build_timeline_with_warning() {
        ScriptDevTask task = new ScriptDevTask();
        task.setId(5L);
        task.setTaskNo("SD1");
        task.setStatus("SUCCEEDED_WITH_WARNING");
        task.setStage("SUCCEEDED_WITH_WARNING");
        task.setRoundNo(1);
        task.setErrorMessage("试过的关键词都只有一页，已标记为未验证");
        when(devTaskService.getById(5L)).thenReturn(task);

        ScriptRevision revision = revision(ScriptRevisionStatusEnum.READY_TO_APPLY);
        revision.setTaskId(5L);
        revision.setRoundNo(1);
        revision.setPaginationStatus("SKIPPED");
        when(revisionService.listByTask(5L)).thenReturn(java.util.List.of(revision));

        ScriptRevisionEvent event = new ScriptRevisionEvent();
        event.setId(1L);
        event.setEventType(ScriptPipelineNodeId.PAGINATION.getName());
        event.setStatus("SKIPPED");
        event.setSummary("试过的关键词都只有一页");
        when(revisionService.listEvents(100L)).thenReturn(java.util.List.of(event));

        ScriptTaskTimelineVO timeline = service.getTaskTimeline(5L);

        assertEquals("READY_WITH_WARNING", timeline.getConclusionCode());
        assertTrue(timeline.getNextAction().contains("分页未验证"));
        assertEquals(1, timeline.getRounds().size());
        assertEquals("分页检查", timeline.getRounds().get(0).getEvents().get(0).getEventTypeText());
        assertEquals("SKIPPED", timeline.getRounds().get(0).getPaginationStatus());
    }
}
