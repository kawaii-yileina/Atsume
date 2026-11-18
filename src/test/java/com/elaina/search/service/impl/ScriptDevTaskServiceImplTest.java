package com.elaina.search.service.impl;
import com.elaina.search.service.impl.script.ScriptDevTaskServiceImpl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.mapper.script.ScriptDevTaskMapper;
import com.elaina.search.model.entity.script.ScriptDevTask;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 脚本开发任务服务测试：启动僵尸任务回收
 *
 * @author elaina
 */
class ScriptDevTaskServiceImplTest {

    private ScriptDevTaskMapper scriptDevTaskMapper;

    private ScriptDevTaskServiceImpl service;

    @BeforeEach
    void setUp() {
        scriptDevTaskMapper = mock(ScriptDevTaskMapper.class);
        service = new ScriptDevTaskServiceImpl(scriptDevTaskMapper, new ScriptProperties());
    }

    @Test
    @DisplayName("回收非终态任务：批量标记失败并返回条数")
    void should_fail_active_tasks() {
        when(scriptDevTaskMapper.update(any(ScriptDevTask.class), any())).thenReturn(3);
        assertEquals(3, service.failActiveTasks("服务重启导致任务中断，请重新开始"));
        verify(scriptDevTaskMapper).update(any(ScriptDevTask.class), any());
    }
}
