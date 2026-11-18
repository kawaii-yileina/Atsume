package com.elaina.search.ai.proxy;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import com.elaina.search.annotation.AuthCheck;
import com.elaina.search.annotation.RateLimit;
import com.elaina.search.model.enums.UserRoleEnum;
import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.service.user.UserService;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/**
 * Python AI 的唯一 HTTP 入口，前端仍只访问单体。
 */
@RestController
@RequestMapping
@RequiredArgsConstructor
public class AiProxyController {

    private final AiPyClient aiPyClient;

    private final UserService userService;

    @RateLimit(action = "agent-chat", perSecond = 10.0 / 60.0)
    @PostMapping("/agent/chat/stream")
    public ResponseEntity<StreamingResponseBody> chatStream(@RequestBody ChatBody body,
                                                            HttpServletRequest request) {
        LoginUserVO user = userService.getLoginUser(request);
        return aiPyClient.stream(HttpMethod.POST, "/api/agent/chat/stream", json(body),
                userId(user), isAdmin(user));
    }

    @RateLimit(action = "agent-chat", perSecond = 10.0 / 60.0)
    @PostMapping("/agent/chat")
    public ResponseEntity<String> chat(@RequestBody ChatBody body,
                                        HttpServletRequest request) {
        LoginUserVO user = userService.getLoginUser(request);
        return aiPyClient.exchange(HttpMethod.POST, "/api/agent/chat", json(body),
                userId(user), isAdmin(user));
    }

    @GetMapping("/agent/sessions")
    public ResponseEntity<String> sessions(HttpServletRequest request) {
        LoginUserVO user = userService.getLoginUser(request);
        return aiPyClient.exchange(HttpMethod.GET, "/api/agent/sessions", null,
                userId(user), isAdmin(user));
    }

    @GetMapping("/agent/session/{sessionKey}/messages")
    public ResponseEntity<String> messages(@PathVariable String sessionKey,
                                           HttpServletRequest request) {
        LoginUserVO user = userService.getLoginUser(request);
        return aiPyClient.exchange(HttpMethod.GET,
                "/api/agent/session/" + encode(sessionKey) + "/messages", null,
                userId(user), isAdmin(user));
    }

    @DeleteMapping("/agent/session/{sessionKey}")
    public ResponseEntity<String> deleteSession(@PathVariable String sessionKey,
                                                HttpServletRequest request) {
        LoginUserVO user = userService.getLoginUser(request);
        return aiPyClient.exchange(HttpMethod.DELETE,
                "/api/agent/session/" + encode(sessionKey), null,
                userId(user), isAdmin(user));
    }

    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    @GetMapping("/admin/llm/configs")
    public ResponseEntity<String> llmConfigs(HttpServletRequest request) {
        return admin(HttpMethod.GET, "/api/ai-py/admin/llm/configs", null, request);
    }

    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    @PutMapping("/admin/llm/configs/{role}")
    public ResponseEntity<String> saveLlm(@PathVariable String role,
                                          @RequestBody LlmConfigBody body,
                                          HttpServletRequest request) {
        return admin(HttpMethod.PUT, "/api/ai-py/admin/llm/configs/" + encode(role), json(body), request);
    }

    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    @DeleteMapping("/admin/llm/configs/{role}")
    public ResponseEntity<String> resetLlm(@PathVariable String role, HttpServletRequest request) {
        return admin(HttpMethod.DELETE, "/api/ai-py/admin/llm/configs/" + encode(role), null, request);
    }

    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    @PostMapping("/admin/llm/reload")
    public ResponseEntity<String> reloadLlm(HttpServletRequest request) {
        return admin(HttpMethod.POST, "/api/ai-py/admin/llm/reload", null, request);
    }

    @RateLimit(action = "script-dev", perSecond = 1.0 / 60.0)
    @PostMapping("/script/dev/tasks")
    public ResponseEntity<String> createTask(@RequestBody ScriptTaskBody body,
                                              HttpServletRequest request) {
        return user(HttpMethod.POST, "/api/ai-py/script/dev/tasks", json(body), request);
    }

    @GetMapping("/script/dev/tasks/{taskNo}")
    public ResponseEntity<String> getTask(@PathVariable String taskNo, HttpServletRequest request) {
        return user(HttpMethod.GET, "/api/ai-py/script/dev/tasks/" + encode(taskNo), null, request);
    }

    @GetMapping("/script/dev/tasks")
    public ResponseEntity<String> listTasks(HttpServletRequest request) {
        return user(HttpMethod.GET, "/api/ai-py/script/dev/tasks" + query(request), null, request);
    }

    @PostMapping("/script/dev/tasks/{id}/cancel")
    public ResponseEntity<String> cancelTask(@PathVariable long id, HttpServletRequest request) {
        return user(HttpMethod.POST, "/api/ai-py/script/dev/tasks/" + id + "/cancel", null, request);
    }

    @PostMapping("/script/dev/tasks/{id}/retry")
    public ResponseEntity<String> retryTask(@PathVariable long id, HttpServletRequest request) {
        return user(HttpMethod.POST, "/api/ai-py/script/dev/tasks/" + id + "/retry", null, request);
    }

    @GetMapping("/script/revisions")
    public ResponseEntity<String> listRevisions(HttpServletRequest request) {
        return user(HttpMethod.GET, "/api/ai-py/script/revisions" + query(request), null, request);
    }

    @GetMapping("/script/revisions/{id}")
    public ResponseEntity<String> getRevision(@PathVariable long id, HttpServletRequest request) {
        return user(HttpMethod.GET, "/api/ai-py/script/revisions/" + id, null, request);
    }

    @PostMapping("/script/revisions/{id}/apply")
    public ResponseEntity<String> applyRevision(@PathVariable long id, HttpServletRequest request) {
        return user(HttpMethod.POST, "/api/ai-py/script/revisions/" + id + "/apply", null, request);
    }

    @PostMapping("/script/revisions/{id}/request-public")
    public ResponseEntity<String> requestPublic(@PathVariable long id, HttpServletRequest request) {
        return user(HttpMethod.POST, "/api/ai-py/script/revisions/" + id + "/request-public",
                null, request);
    }

    @DeleteMapping("/script/revisions/{id}")
    public ResponseEntity<String> deleteRevision(@PathVariable long id, HttpServletRequest request) {
        return user(HttpMethod.DELETE, "/api/ai-py/script/revisions/" + id, null, request);
    }

    @GetMapping("/script/sources")
    public ResponseEntity<String> mySources(HttpServletRequest request) {
        return user(HttpMethod.GET, "/api/ai-py/script/sources", null, request);
    }

    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    @GetMapping("/admin/script/revisions")
    public ResponseEntity<String> adminRevisions(HttpServletRequest request) {
        return admin(HttpMethod.GET, "/api/ai-py/admin/script/revisions" + query(request),
                null, request);
    }

    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    @GetMapping("/admin/script/revisions/{id}")
    public ResponseEntity<String> adminRevision(@PathVariable long id, HttpServletRequest request) {
        return admin(HttpMethod.GET, "/api/ai-py/admin/script/revisions/" + id, null, request);
    }

    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    @PostMapping("/admin/script/revisions/{id}/ai-review")
    public ResponseEntity<String> adminReview(@PathVariable long id, HttpServletRequest request) {
        return admin(HttpMethod.POST, "/api/ai-py/admin/script/revisions/" + id + "/ai-review",
                null, request);
    }

    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    @PostMapping("/admin/script/revisions/{id}/approve")
    public ResponseEntity<String> adminApprove(@PathVariable long id, HttpServletRequest request) {
        return admin(HttpMethod.POST, "/api/ai-py/admin/script/revisions/" + id + "/approve",
                null, request);
    }

    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    @PostMapping("/admin/script/revisions/{id}/reject")
    public ResponseEntity<String> adminReject(@PathVariable long id,
                                              @RequestParam(required = false) String reason,
                                              HttpServletRequest request) {
        return admin(HttpMethod.POST, "/api/ai-py/admin/script/revisions/" + id + "/reject"
                + query(request), null, request);
    }

    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    @GetMapping("/admin/script/sources")
    public ResponseEntity<String> adminSources(HttpServletRequest request) {
        return admin(HttpMethod.GET, "/api/ai-py/admin/script/sources" + query(request),
                null, request);
    }

    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    @PostMapping("/admin/script/sources/{id}/disable")
    public ResponseEntity<String> disableSource(@PathVariable long id, HttpServletRequest request) {
        return admin(HttpMethod.POST, "/api/ai-py/admin/script/sources/" + id + "/disable",
                null, request);
    }

    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    @PostMapping("/admin/script/sources/{id}/enable")
    public ResponseEntity<String> enableSource(@PathVariable long id, HttpServletRequest request) {
        return admin(HttpMethod.POST, "/api/ai-py/admin/script/sources/" + id + "/enable",
                null, request);
    }

    private String json(Object body) {
        return com.elaina.search.utils.text.JsonUtils.toJson(body == null ? Map.of() : body);
    }

    private ResponseEntity<String> user(HttpMethod method, String path, String body,
                                        HttpServletRequest request) {
        LoginUserVO user = userService.getLoginUser(request);
        return aiPyClient.exchange(method, path, body, userId(user), isAdmin(user));
    }

    private ResponseEntity<String> admin(HttpMethod method, String path, String body,
                                         HttpServletRequest request) {
        LoginUserVO user = userService.getLoginUserMustLogin(request);
        return aiPyClient.exchange(method, path, body, user.getId(), true);
    }

    private Long userId(LoginUserVO user) {
        return user == null ? null : user.getId();
    }

    private boolean isAdmin(LoginUserVO user) {
        return user != null && UserRoleEnum.ADMIN.getValue().equals(user.getUserRole());
    }

    private String query(HttpServletRequest request) {
        Map<String, String[]> params = request.getParameterMap();
        if (params.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder("?");
        for (Map.Entry<String, String[]> entry : params.entrySet()) {
            for (String value : entry.getValue()) {
                if (builder.length() > 1) {
                    builder.append('&');
                }
                builder.append(encode(entry.getKey())).append('=')
                        .append(encode(value == null ? "" : value));
            }
        }
        return builder.toString();
    }

    public record ChatBody(String sessionId, String message) {
    }

    public record LlmConfigBody(String baseUrl, String model, String apiKey, Double temperature,
                                Integer maxTokens, Integer timeoutSeconds, Boolean enabled) {
    }

    public record ScriptTaskBody(String kind, String sourceScriptName, String targetUrl,
                                 String requirement, String visibility) {
    }

    private String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}
