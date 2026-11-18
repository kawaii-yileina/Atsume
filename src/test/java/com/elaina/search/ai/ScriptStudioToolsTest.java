package com.elaina.search.ai;
import com.elaina.search.ai.tools.ScriptStudioTools;

import java.util.List;

import com.elaina.search.model.dto.script.ScriptDevTaskCreateRequest;
import com.elaina.search.model.vo.script.ScriptDevTaskVO;
import com.elaina.search.service.script.ScriptDevAppService;
import com.elaina.search.service.script.ScriptSourceService;
import com.elaina.search.service.personal.TasteProfileService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 脚本工坊对话工具测试：任务提交与参数校验
 *
 * @author elaina
 */
class ScriptStudioToolsTest {

    private ScriptDevAppService scriptDevAppService;

    private ScriptSourceService scriptSourceService;

    private TasteProfileService tasteProfileService;

    private ScriptStudioTools tools;

    @BeforeEach
    void setUp() {
        scriptDevAppService = mock(ScriptDevAppService.class);
        scriptSourceService = mock(ScriptSourceService.class);
        tasteProfileService = mock(TasteProfileService.class);
        tools = new ScriptStudioTools(scriptDevAppService, scriptSourceService, tasteProfileService);
        when(scriptSourceService.listActive()).thenReturn(List.of());
    }

    @Test
    @DisplayName("未登录用户：提示先登录")
    void should_require_login() {
        when(tasteProfileService.resolveUserIdFromSession("s1")).thenReturn(null);
        assertTrue(tools.developOrFixSource("s1", "https://x.com", "需求", "PRIVATE").contains("登录"));
    }

    @Test
    @DisplayName("提交成功：返回任务号并默认新建")
    void should_submit_task() {
        when(tasteProfileService.resolveUserIdFromSession("s1")).thenReturn(9L);
        when(scriptDevAppService.createTask(anyLong(), any()))
                .thenReturn(ScriptDevTaskVO.builder().taskNo("SD123").build());
        String message = tools.developOrFixSource("s1", "https://x.com", "抓图集", "PRIVATE");
        assertTrue(message.contains("SD123"));
        ArgumentCaptor<ScriptDevTaskCreateRequest> captor =
                ArgumentCaptor.forClass(ScriptDevTaskCreateRequest.class);
        verify(scriptDevAppService).createTask(anyLong(), captor.capture());
        assertEquals("NEW", captor.getValue().getKind());
        assertEquals("https://x.com", captor.getValue().getTargetUrl());
    }

    @Test
    @DisplayName("缺少目标地址：拒绝")
    void should_reject_blank_target() {
        when(tasteProfileService.resolveUserIdFromSession("s1")).thenReturn(9L);
        assertTrue(tools.developOrFixSource("s1", "", "需求", "PRIVATE").contains("目标站点"));
    }
}
