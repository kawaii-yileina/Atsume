package com.elaina.search.controller;

import java.util.List;

import com.elaina.search.ai.AgentChatResponse;
import com.elaina.search.ai.AgentChatService;
import com.elaina.search.ai.AgentSessionService;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.manager.RateLimiterManager;
import com.elaina.search.model.entity.ChatMessageEntity;
import com.elaina.search.model.vo.AgentSessionVO;
import com.elaina.search.model.vo.LoginUserVO;
import com.elaina.search.service.UserService;
import com.elaina.search.utils.NetUtils;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 智能体会话接口（/agent 独立入口，与 /search 完全解耦）
 * <p>控制器仅做参数校验与编排，会话管理委托 AgentSessionService（架构守卫：不直访 mapper）。</p>
 *
 * @author elaina
 */
@RestController
@RequestMapping("/agent")
@Slf4j
@RequiredArgsConstructor
@Validated
public class AgentController {

    private final AgentChatService agentChatService;

    private final AgentSessionService agentSessionService;

    private final UserService userService;

    private final RateLimiterManager rateLimiterManager;

    /**
     * 对话请求体
     */
    @Data
    public static class AgentChatRequest {
        @NotBlank(message = "会话 id 不能为空")
        private String sessionId;

        @NotBlank(message = "消息不能为空")
        private String message;
    }

    /**
     * 发起对话（限流 10 次/分钟/IP）
     */
    @PostMapping("/chat")
    public BaseResponse<AgentChatResponse> chat(@RequestBody AgentChatRequest chatRequest,
                                                HttpServletRequest request) {
        rateLimiterManager.checkRate(NetUtils.getClientIp(request), "agent-chat");
        ThrowUtils.throwIf(chatRequest.getMessage().length() > 500,
                ErrorCode.PARAMS_ERROR, "消息最长 500 字");
        LoginUserVO loginUser = userService.getLoginUser(request);
        Long userId = loginUser == null ? null : loginUser.getId();
        return ResultUtils.success(agentChatService.chat(
                chatRequest.getSessionId(), chatRequest.getMessage(), userId));
    }

    /**
     * 我的会话列表（登录用户视角）
     */
    @GetMapping("/sessions")
    public BaseResponse<List<AgentSessionVO>> listSessions(HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        return ResultUtils.success(agentSessionService.listSessions(loginUser.getId()));
    }

    /**
     * 会话消息记录（匿名会话靠持有 sessionKey 授权；登录会话仅本人）
     */
    @GetMapping("/session/{sessionKey}/messages")
    public BaseResponse<List<ChatMessageEntity>> listMessages(@PathVariable String sessionKey,
                                                              HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUser(request);
        Long userId = loginUser == null ? null : loginUser.getId();
        return ResultUtils.success(agentSessionService.getMessages(sessionKey, userId));
    }

    /**
     * 删除会话（仅本人）
     */
    @DeleteMapping("/session/{sessionKey}")
    public BaseResponse<Boolean> deleteSession(@PathVariable String sessionKey,
                                               HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        return ResultUtils.success(agentSessionService.deleteSession(sessionKey, loginUser.getId()));
    }
}
