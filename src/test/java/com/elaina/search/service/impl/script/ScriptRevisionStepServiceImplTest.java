package com.elaina.search.service.impl.script;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.elaina.search.mapper.script.ScriptRevisionStepMapper;
import com.elaina.search.model.entity.script.ScriptRevisionStep;
import com.elaina.search.model.enums.ScriptRevisionStepStatusEnum;
import com.elaina.search.script.doctor.pipeline.graph.ScriptPipelineNodeId;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 步骤结果服务测试：同一修订同一步骤只保留一行，重复执行递增 attempt_no。
 *
 * @author elaina
 */
class ScriptRevisionStepServiceImplTest {

    private ScriptRevisionStepMapper mapper;

    private ScriptRevisionStepServiceImpl service;

    @BeforeEach
    void setUp() {
        mapper = mock(ScriptRevisionStepMapper.class);
        service = new ScriptRevisionStepServiceImpl(mapper);
    }

    @Test
    @DisplayName("首次执行：新建 RUNNING 行且 attempt_no 为 1")
    void should_insert_running_row_on_first_begin() {
        when(mapper.selectOne(any())).thenReturn(null);

        service.begin(100L, 2, ScriptPipelineNodeId.STATIC.getName(), "静态检查");

        ArgumentCaptor<ScriptRevisionStep> captor = ArgumentCaptor.forClass(ScriptRevisionStep.class);
        verify(mapper).insert(captor.capture());
        ScriptRevisionStep inserted = captor.getValue();
        assertEquals(100L, inserted.getRevisionId());
        assertEquals(ScriptPipelineNodeId.STATIC.getName(), inserted.getStepId());
        assertEquals(ScriptRevisionStepStatusEnum.RUNNING.getValue(), inserted.getStatus());
        assertEquals(1, inserted.getAttemptNo());
        assertEquals(2, inserted.getRoundNo());
    }

    @Test
    @DisplayName("重复执行：更新原行并递增 attempt_no，不新增记录")
    void should_update_attempt_on_repeated_begin() {
        ScriptRevisionStep existing = new ScriptRevisionStep();
        existing.setId(7L);
        existing.setRevisionId(100L);
        existing.setStepId(ScriptPipelineNodeId.STATIC.getName());
        existing.setAttemptNo(1);
        when(mapper.selectOne(any())).thenReturn(existing);

        service.begin(100L, 2, ScriptPipelineNodeId.STATIC.getName(), "静态检查");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<UpdateWrapper<ScriptRevisionStep>> captor =
                ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(mapper).update(isNull(), captor.capture());
        UpdateWrapper<ScriptRevisionStep> update = captor.getValue();
        // 原 attempt_no 为 1，再次进入同一节点应更新为 2
        org.junit.jupiter.api.Assertions.assertTrue(
                update.getSqlSet().contains("attempt_no"), update.getSqlSet());
        org.junit.jupiter.api.Assertions.assertTrue(
                update.getParamNameValuePairs().containsValue(2),
                update.getParamNameValuePairs().toString());
        verify(mapper, never()).insert(any(ScriptRevisionStep.class));
    }

    @Test
    @DisplayName("终态写入：没有 RUNNING 行时补建一行")
    void should_insert_terminal_row_when_begin_was_not_recorded() {
        when(mapper.selectOne(any())).thenReturn(null);

        service.finish(100L, 1, ScriptPipelineNodeId.GENERATE.getName(), "生成脚本",
                ScriptRevisionStepStatusEnum.PASS.getValue(), "生成脚本", "{}", 12L);

        ArgumentCaptor<ScriptRevisionStep> captor = ArgumentCaptor.forClass(ScriptRevisionStep.class);
        verify(mapper).insert(captor.capture());
        ScriptRevisionStep inserted = captor.getValue();
        assertEquals(ScriptRevisionStepStatusEnum.PASS.getValue(), inserted.getStatus());
        assertEquals(1, inserted.getAttemptNo());
        assertEquals(12L, inserted.getDurationMs());
        assertNotNull(inserted.getSummary());
    }

    @Test
    @DisplayName("终态写入：已有行时只更新结果")
    void should_update_existing_row_on_finish() {
        ScriptRevisionStep existing = new ScriptRevisionStep();
        existing.setId(7L);
        existing.setRevisionId(100L);
        existing.setStepId(ScriptPipelineNodeId.STATIC.getName());
        when(mapper.selectOne(any())).thenReturn(existing);

        service.finish(100L, 1, ScriptPipelineNodeId.STATIC.getName(), "静态检查",
                ScriptRevisionStepStatusEnum.FAIL.getValue(), "未通过", null, 8L);

        verify(mapper).update(isNull(), any(UpdateWrapper.class));
        verify(mapper, never()).insert(any(ScriptRevisionStep.class));
    }

    @Test
    @DisplayName("按修订读取步骤结果")
    void should_list_steps_by_revision() {
        when(mapper.selectList(any())).thenReturn(List.of());

        List<ScriptRevisionStep> steps = service.listByRevision(100L);

        assertEquals(0, steps.size());
        verify(mapper).selectList(any());
    }
}
