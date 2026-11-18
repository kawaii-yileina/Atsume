package com.elaina.search.controller.chat;

import java.util.List;

import com.elaina.search.annotation.RateLimit;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.dto.chat.SendMessageRequest;
import com.elaina.search.model.vo.chat.ConversationVO;
import com.elaina.search.model.vo.chat.PrivateMessageVO;
import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.service.chat.PrivateMessageService;
import com.elaina.search.service.user.UserService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 私聊 HTTP 入口：前端通过 HTTP 发信，服务端持久化，前端轮询读取。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/message")
@RequiredArgsConstructor
public class PrivateMessageController {

    private final PrivateMessageService messageService;

    private final UserService userService;

    @RateLimit(action = "message-send", perSecond = 3.0)
    @PostMapping("/send")
    public BaseResponse<PrivateMessageVO> send(@RequestBody @Valid SendMessageRequest request,
                                                HttpServletRequest httpRequest) {
        return ResultUtils.success(messageService.send(currentUserId(httpRequest), request));
    }

    @GetMapping("/conversations")
    public BaseResponse<List<ConversationVO>> conversations(HttpServletRequest httpRequest) {
        return ResultUtils.success(messageService.listConversations(currentUserId(httpRequest)));
    }

    @GetMapping("/conversation/{peerId}")
    public BaseResponse<List<PrivateMessageVO>> messages(@PathVariable long peerId,
                                                        @RequestParam(defaultValue = "100") int limit,
                                                        HttpServletRequest httpRequest) {
        return ResultUtils.success(messageService.listMessages(
                currentUserId(httpRequest), peerId, limit));
    }

    @PostMapping("/read/{peerId}")
    public BaseResponse<Boolean> read(@PathVariable long peerId,
                                      @RequestParam(required = false) Long minId,
                                      @RequestParam(required = false) Long maxId,
                                      HttpServletRequest httpRequest) {
        messageService.markRead(currentUserId(httpRequest), peerId, minId, maxId);
        return ResultUtils.success(true);
    }

    @GetMapping("/unread-count")
    public BaseResponse<Long> unreadCount(HttpServletRequest httpRequest) {
        return ResultUtils.success(messageService.unreadCount(currentUserId(httpRequest)));
    }

    private long currentUserId(HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        return loginUser.getId();
    }
}
