package com.elaina.search.ai.agent;

import java.util.List;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.mapper.ai.ChatMessageMapper;
import com.elaina.search.mapper.ai.ChatSessionMapper;
import com.elaina.search.model.entity.ai.ChatMessageEntity;
import com.elaina.search.model.entity.ai.ChatSession;
import com.elaina.search.model.vo.user.AgentSessionVO;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Agent 会话管理服务（会话列表/消息记录/删除，供控制器使用）。
 *
 * 桌面版单用户，会话就是本机会话；持有 sessionKey 即可访问。
 *
 * @author elaina
 */
@Service
@RequiredArgsConstructor
public class AgentSessionService {

    private final ChatSessionMapper chatSessionMapper;

    private final ChatMessageMapper chatMessageMapper;

    /**
     * 会话列表（最多 50 条）。
     */
    public List<AgentSessionVO> listSessions() {
        return chatSessionMapper.selectList(new LambdaQueryWrapper<ChatSession>()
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
     * 会话消息记录。
     */
    public List<ChatMessageEntity> getMessages(String sessionKey) {
        requireSession(sessionKey);
        return chatMessageMapper.selectList(new LambdaQueryWrapper<ChatMessageEntity>()
                .eq(ChatMessageEntity::getSessionKey, sessionKey)
                .orderByAsc(ChatMessageEntity::getCreateTime, ChatMessageEntity::getId));
    }

    /**
     * 删除会话。
     */
    public boolean deleteSession(String sessionKey) {
        ChatSession session = requireSession(sessionKey);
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
