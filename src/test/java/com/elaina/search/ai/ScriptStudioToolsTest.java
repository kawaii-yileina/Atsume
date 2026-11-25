package com.elaina.search.ai;

import java.util.List;

import com.elaina.search.ai.tools.ScriptStudioTools;
import com.elaina.search.model.dto.script.ScriptDevTaskCreateRequest;
import com.elaina.search.model.vo.script.ScriptDevTaskVO;
import com.elaina.search.service.script.ScriptDevAppService;
import com.elaina.search.service.script.ScriptSourceService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 脚本工坊对话工具测试：任务提交与参数校验。
 *
 * @author elaina
 */
class ScriptStudioToolsTest {

    private ScriptDevAppService scriptDevAppService;

    private ScriptSourceService scriptSourceService;

    private ScriptStudioTools tools;

    @BeforeEach
    void setUp() {
        scriptDevAppService = mock(ScriptDevAppService.class);
        scriptSourceService = mock(ScriptSourceService.class);
        tools = new ScriptStudioTools(scriptDevAppService, scriptSourceService,
                mock(com.elaina.search.script.model.ScriptRegistry.class));
        when(scriptSourceService.listActive()).thenReturn(List.of());
    }

    @Test
    @DisplayName("提交成功：返回任务号并默认新建")
    void should_submit_task() {
        when(scriptDevAppService.createTask(any()))
                .thenReturn(ScriptDevTaskVO.builder().taskNo("SD123").build());
        String message = tools.developOrFixSource("s1", "https://x.com", "抓图集");
        assertTrue(message.contains("SD123"));
        ArgumentCaptor<ScriptDevTaskCreateRequest> captor =
                ArgumentCaptor.forClass(ScriptDevTaskCreateRequest.class);
        verify(scriptDevAppService).createTask(captor.capture());
        assertEquals("NEW", captor.getValue().getKind());
        assertEquals("https://x.com", captor.getValue().getTargetUrl());
    }

    @Test
    @DisplayName("缺少目标地址：拒绝")
    void should_reject_blank_target() {
        assertTrue(tools.developOrFixSource("s1", "", "需求").contains("目标站点"));
    }
}
