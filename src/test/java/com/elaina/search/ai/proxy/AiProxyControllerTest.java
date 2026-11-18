package com.elaina.search.ai.proxy;

import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.service.user.UserService;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiProxyControllerTest {

    @Mock
    private AiPyClient aiPyClient;

    @Mock
    private UserService userService;

    @InjectMocks
    private AiProxyController controller;

    @Test
    void forwards_sessions_with_login_user() {
        LoginUserVO user = LoginUserVO.builder().id(9L).userRole("user").build();
        ResponseEntity<String> expected = ResponseEntity.ok("{}");
        when(userService.getLoginUser(any())).thenReturn(user);
        when(aiPyClient.exchange(eq(HttpMethod.GET), eq("/api/agent/sessions"),
                isNull(), eq(9L), eq(false))).thenReturn(expected);

        ResponseEntity<String> response = controller.sessions(new MockHttpServletRequest());
        assertSame(expected, response);
        verify(aiPyClient).exchange(HttpMethod.GET, "/api/agent/sessions", null, 9L, false);
    }

    @Test
    void forwards_admin_llm_with_admin_role() {
        LoginUserVO user = LoginUserVO.builder().id(1L).userRole("admin").build();
        ResponseEntity<String> expected = ResponseEntity.ok("{}");
        when(userService.getLoginUserMustLogin(any())).thenReturn(user);
        when(aiPyClient.exchange(eq(HttpMethod.GET), eq("/api/ai-py/admin/llm/configs"),
                isNull(), eq(1L), eq(true))).thenReturn(expected);

        assertSame(expected, controller.llmConfigs(new MockHttpServletRequest()));
    }

    @Test
    void forwards_stream_body() {
        LoginUserVO user = LoginUserVO.builder().id(9L).userRole("user").build();
        ResponseEntity<StreamingResponseBody> expected = ResponseEntity.ok(output -> { });
        when(userService.getLoginUser(any())).thenReturn(user);
        when(aiPyClient.stream(eq(HttpMethod.POST), eq("/api/agent/chat/stream"),
                eq("{\"sessionId\":\"s\",\"message\":\"m\"}"), eq(9L), eq(false))).thenReturn(expected);

        assertSame(expected, controller.chatStream(new AiProxyController.ChatBody("s", "m"), new MockHttpServletRequest()));
    }
}
