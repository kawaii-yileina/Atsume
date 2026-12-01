package com.elaina.search.service.impl;
import com.elaina.search.service.impl.script.ScriptDevTaskServiceImpl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.elaina.search.mapper.script.ScriptDevTaskMapper;
import com.elaina.search.model.entity.script.ScriptDevTask;

import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 脚本开发任务服务测试：启动僵尸任务回收
 *
 * @author elaina
 */
class ScriptDevTaskServiceImplTest {

    private ScriptDevTaskMapper scriptDevTaskMapper;

    private ScriptDevTaskServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        // 条件更新使用 LambdaUpdateWrapper，单元测试里需要先注册实体元数据
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), ScriptDevTask.class);
    }

    @BeforeEach
    void setUp() {
        scriptDevTaskMapper = mock(ScriptDevTaskMapper.class);
        service = new ScriptDevTaskServiceImpl(scriptDevTaskMapper);
    }

    @Test
    @DisplayName("回收非终态任务：批量标记失败并返回条数")
    void should_fail_active_tasks() {
        when(scriptDevTaskMapper.update(any(ScriptDevTask.class), any())).thenReturn(3);
        assertEquals(3, service.failActiveTasks("服务重启导致任务中断，请重新开始"));
        verify(scriptDevTaskMapper).update(any(ScriptDevTask.class), any());
    }

    @Test
    @DisplayName("状态推进刷新更新时间，任务列表不会停在创建时间")
    void should_refresh_update_time_on_status_change() {
        when(scriptDevTaskMapper.update(any(ScriptDevTask.class), any())).thenReturn(1);

        service.markFailed(1L, "生成失败");

        ArgumentCaptor<ScriptDevTask> captor = ArgumentCaptor.forClass(ScriptDevTask.class);
        verify(scriptDevTaskMapper, atLeastOnce()).update(captor.capture(), any());
        assertTrue(captor.getAllValues().stream()
                .filter(java.util.Objects::nonNull)
                .anyMatch(update -> update.getUpdateTime() != null));
    }

    @Test
    @DisplayName("带续跑点失败：写入续跑字段并刷新更新时间")
    void should_refresh_update_time_when_failing_with_resume() {
        service.markFailedWithResume(1L, "源站暂时不可用", "TEST", 6L);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaUpdateWrapper<ScriptDevTask>> captor =
                ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(scriptDevTaskMapper).update(isNull(), captor.capture());
        String sqlSet = captor.getValue().getSqlSet();
        assertTrue(sqlSet.contains("resume_node"), sqlSet);
        assertTrue(sqlSet.contains("resume_revision_id"), sqlSet);
        assertTrue(sqlSet.contains("update_time"), sqlSet);
    }

    @Test
    @DisplayName("任务视图：续跑节点转成中文，并透出复用的修订 id")
    void should_expose_resume_point_in_task_view() {
        ScriptDevTask task = new ScriptDevTask();
        task.setId(6L);
        task.setTaskNo("SD2");
        task.setStatus("FAILED");
        task.setStage("FAILED");
        task.setResumeNode("AI_REVIEW");
        task.setResumeRevisionId(104L);

        var vo = service.toVo(task);

        assertEquals("AI_REVIEW", vo.getResumeNode());
        assertEquals("安全审核", vo.getResumeNodeText());
        assertEquals(104L, vo.getResumeRevisionId());
    }
}
