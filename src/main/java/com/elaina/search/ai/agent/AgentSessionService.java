package com.elaina.search.ai.agent;

import java.util.List;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.elaina.search.ai.memory.DbChatMemoryStore;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.mapper.ai.ChatMessageMapper;
import com.elaina.search.mapper.ai.ChatSessionMapper;
import com.elaina.search.model.entity.ai.ChatMessageEntity;
import com.elaina.search.model.entity.ai.ChatSession;
import com.elaina.search.model.vo.user.AgentSessionVO;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Agent 会话管理服务（会话列表/消息记录/删除，供控制器使用）
 * 架构约束：控制器禁止直访 mapper（ArchUnit），会话管理收口在本服务。
 *
 * @author elaina
 */
@Service
@RequiredArgsConstructor
public class AgentSessionService {

    private final ChatSessionMapper chatSessionMapper;

    private final ChatMessageMapper chatMessageMapper;

    private final DbChatMemoryStore memoryStore;

    /**
     * 我的会话列表（登录用户视角，最多 50 条）
     */
    public List<AgentSessionVO> listSessions(long userId) {
        return chatSessionMapper.selectList(new LambdaQueryWrapper<ChatSession>()
                        .eq(ChatSession::getUserId, userId)
                        .orderByDesc(ChatSession::getUpdateTime)
                        .last("LIMIT 50"))
                .stream()
                .map(session -> AgentSessionVO.builder()
                        .sessionKey(session.getSessionKey())
                        .title(session.getTitle())
                        .updateTime(session.getUpdateTime())
                        .build())
                .collect(Collectors.toList());
    }

    /**
     * 会话消息记录（归属校验：登录会话仅本人可见；匿名会话靠持有 sessionKey 授权）
     *
     * @param currentUserId 当前登录用户 id，匿名时为 null
     */
    public List<ChatMessageEntity> getMessages(String sessionKey, Long currentUserId) {
        ChatSession session = requireSession(sessionKey);
        if (session.getUserId() != null) {
            ThrowUtils.throwIf(currentUserId == null, ErrorCode.NOT_LOGIN_ERROR);
            ThrowUtils.throwIf(!session.getUserId().equals(currentUserId), ErrorCode.NO_AUTH_ERROR);
        }
        return chatMessageMapper.selectList(new LambdaQueryWrapper<ChatMessageEntity>()
                .eq(ChatMessageEntity::getSessionKey, sessionKey)
                .orderByAsc(ChatMessageEntity::getCreateTime, ChatMessageEntity::getId));
    }

    /**
     * 删除会话（仅本人）
     */
    public boolean deleteSession(String sessionKey, long userId) {
        ChatSession session = requireSession(sessionKey);
        ThrowUtils.throwIf(!session.getUserId().equals(userId), ErrorCode.NO_AUTH_ERROR);
        return chatSessionMapper.deleteById(session.getId()) > 0;
    }

    private ChatSession requireSession(String sessionKey) {
        ChatSession session = chatSessionMapper.selectOne(new LambdaQueryWrapper<ChatSession>()
                .eq(ChatSession::getSessionKey, sessionKey));
        if (session == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "会话不存在");
        }
        return session;
    }
}
