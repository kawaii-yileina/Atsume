package com.elaina.search.ai.tool;

import java.util.List;
import java.util.Map;

import com.elaina.search.ai.proxy.AiPyProperties;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.manager.SearchFacade;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.entity.script.ScriptSource;
import com.elaina.search.model.vo.search.SearchVO;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.test.ScriptTestRunner;
import com.elaina.search.script.test.TestExecution;
import com.elaina.search.service.personal.DiscoveryService;
import com.elaina.search.service.personal.FavoriteService;
import com.elaina.search.service.personal.SubscriptionService;
import com.elaina.search.service.personal.TasteProfileService;
import com.elaina.search.service.script.ScriptRevisionService;
import com.elaina.search.service.script.ScriptSourceService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ToolHttpControllerTest {

    @Mock
    private AiPyProperties aiPyProperties;

    @Mock
    private SearchFacade searchFacade;

    @Mock
    private ScriptRevisionService scriptRevisionService;

    @Mock
    private ScriptSourceService scriptSourceService;

    @Mock
    private ScriptRegistry scriptRegistry;

    @Mock
    private ScriptTestRunner scriptTestRunner;

    @Mock
    private SubscriptionService subscriptionService;

    @Mock
    private FavoriteService favoriteService;

    @Mock
    private TasteProfileService tasteProfileService;

    @Mock
    private DiscoveryService discoveryService;

    @InjectMocks
    private ToolHttpController controller;

    @BeforeEach
    void setUp() {
        when(aiPyProperties.getInternalToken()).thenReturn("token");
    }

    @Test
    void rejects_invalid_internal_token() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> controller.call(new ToolHttpController.ToolCallRequest("health", Map.of()),
                        "bad", "1", "trace"));
        assertEquals(ErrorCode.NO_AUTH_ERROR.getCode(), error.getCode());
    }

    @Test
    void dispatches_search_with_user_context() {
        SearchVO vo = new SearchVO();
        vo.setTotal(1L);
        when(searchFacade.searchByType(any(), any())).thenReturn(vo);

        BaseResponse<Object> response = controller.call(
                new ToolHttpController.ToolCallRequest("searchByType",
                        Map.of("keyword", "elaina", "searchType", "web", "pageSize", 20)),
                "token", "9", "trace");

        assertEquals(0, response.getCode());
        assertEquals(vo, response.getData());
    }

    @Test
    void runs_script_test_and_returns_terminal_result() {
        when(scriptTestRunner.execute(any(), any(), any()))
                .thenReturn(new TestExecution(true, Map.of("items", List.of()), null, 12L));

        BaseResponse<Object> response = controller.call(
                new ToolHttpController.ToolCallRequest("testScript",
                        Map.of("scriptName", "age", "content",
                                "/* nexus-script {\"name\":\"age\",\"searchType\":\"anime\"} */",
                                "keyword", "test")),
                "token", "9", "trace");

        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) response.getData();
        assertNotNull(data);
        assertEquals(true, data.get("success"));
        assertEquals("SUCCEEDED", data.get("status"));
    }

    @Test
    void rejects_publish_of_other_users_revision() {
        ScriptRevision revision = new ScriptRevision();
        revision.setId(100L);
        revision.setScriptName("age");
        revision.setOwnerUserId(2L);
        revision.setContent("/* nexus-script {\"name\":\"age\",\"searchType\":\"anime\"} */");
        when(scriptRevisionService.getById(100L)).thenReturn(revision);

        BusinessException error = assertThrows(BusinessException.class,
                () -> controller.call(new ToolHttpController.ToolCallRequest("publishScript",
                        Map.of("name", "age", "content", revision.getContent(),
                                "revisionId", 100L, "visibility", "PRIVATE")),
                        "token", "9", "trace"));
        assertEquals(ErrorCode.NO_AUTH_ERROR.getCode(), error.getCode());
    }

    @Test
    void allows_admin_to_publish_another_users_revision() {
        ScriptRevision revision = new ScriptRevision();
        revision.setId(100L);
        revision.setScriptName("age");
        revision.setOwnerUserId(2L);
        revision.setContent("/* nexus-script {\"name\":\"age\",\"searchType\":\"anime\"} */");
        when(scriptRevisionService.getById(100L)).thenReturn(revision);
        ScriptSource source = new ScriptSource();
        source.setId(1L);
        source.setScriptName("age");
        source.setOwnerUserId(2L);
        when(scriptSourceService.getByName("age")).thenReturn(source);
        when(scriptSourceService.applyRevision(any(), any())).thenReturn(source);

        BaseResponse<Object> response = controller.call(
                new ToolHttpController.ToolCallRequest("publishScript",
                        Map.of("name", "age", "content", revision.getContent(),
                                "revisionId", 100L, "visibility", "PUBLIC", "admin", true)),
                "token", "9", "trace");

        assertEquals(0, response.getCode());
    }

    @Test
    void rejects_disable_of_other_users_source() {
        ScriptSource source = new ScriptSource();
        source.setId(1L);
        source.setScriptName("age");
        source.setOwnerUserId(2L);
        when(scriptSourceService.getByName("age")).thenReturn(source);

        BusinessException error = assertThrows(BusinessException.class,
                () -> controller.call(new ToolHttpController.ToolCallRequest("disableScript",
                        Map.of("name", "age")), "token", "9", "trace"));
        assertEquals(ErrorCode.NO_AUTH_ERROR.getCode(), error.getCode());
    }

    @Test
    void health_is_available_for_python_bootstrap() {
        BaseResponse<Object> response = controller.call(
                new ToolHttpController.ToolCallRequest("health", Map.of()),
                "token", "0", "trace");
        assertEquals(0, response.getCode());
        assertEquals(Map.of("status", "UP"), response.getData());
    }
}
