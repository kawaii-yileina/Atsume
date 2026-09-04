package com.elaina.search.ai.memory;

import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.mapper.ChatMessageMapper;
import com.elaina.search.mapper.ChatSessionMapper;
import com.elaina.search.model.entity.ChatMessageEntity;
import com.elaina.search.model.entity.ChatSession;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ChatMessageDeserializer;
import dev.langchain4j.data.message.ChatMessageSerializer;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 数据库会话记忆存储（LangChain4j ChatMemoryStore 实现）
 * <p>双写设计：Agent 记忆本体整存整取于 chat_session.memory_state（LangChain4j 序列化格式）；
 * 展示消息逐条追加于 chat_message（UI 渲染 + 审计）。</p>
 *
 * @author elaina
 */
@Component
@RequiredArgsConstructor
public class DbChatMemoryStore implements PersistedChatMemoryStore {

    private final ChatSessionMapper chatSessionMapper;

    private final ChatMessageMapper chatMessageMapper;

    @Override
    public List<ChatMessage> getMessages(Object memoryId) {
        ChatSession session = requireSession(memoryId);
        if (StringUtils.isBlank(session.getMemoryState())) {
            return List.of();
        }
        return ChatMessageDeserializer.messagesFromJson(session.getMemoryState());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateMessages(Object memoryId, List<ChatMessage> messages) {
        ChatSession session = requireSession(memoryId);
        // 整存整取：LangChain4j 每轮追加后回写全量快照
        ChatSession update = new ChatSession();
        update.setId(session.getId());
        update.setMemoryState(ChatMessageSerializer.messagesToJson(messages));
        chatSessionMapper.updateById(update);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteMessages(Object memoryId) {
        ChatSession session = requireSession(memoryId);
        ChatSession update = new ChatSession();
        update.setId(session.getId());
        update.setMemoryState("[]");
        chatSessionMapper.updateById(update);
        // 展示消息同步清除（隐私红线：用户可清空会话）
        chatMessageMapper.delete(new QueryWrapper<ChatMessageEntity>()
                .eq("sessionKey", session.getSessionKey()));
    }

    @Override
    public List<ChatMessage> getDisplayMessages(Object memoryId) {
        ChatSession session = requireSession(memoryId);
        return chatMessageMapper.selectList(new QueryWrapper<ChatMessageEntity>()
                        .eq("sessionKey", session.getSessionKey())
                        .orderByAsc("createTime", "id"))
                .stream()
                .map(this::toLangChainMessage)
                .toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void appendDisplayMessage(Object memoryId, ChatMessage message) {
        ChatSession session = requireSession(memoryId);
        ChatMessageEntity entity = new ChatMessageEntity();
        entity.setSessionKey(session.getSessionKey());
        entity.setRole(message.type().name().toLowerCase());
        entity.setContent(StringUtils.abbreviate(message.toString(), 60000));
        chatMessageMapper.insert(entity);
    }

    /**
     * 确保会话存在（首次对话时惰性创建），并回填实体供后续操作
     */
    public ChatSession ensureSession(String sessionKey, Long userId) {
        ChatSession session = chatSessionMapper.selectOne(new QueryWrapper<ChatSession>()
                .eq("sessionKey", sessionKey));
        if (session != null) {
            return session;
        }
        session = new ChatSession();
        session.setSessionKey(sessionKey);
        session.setUserId(userId);
        session.setMemoryState("[]");
        boolean saved = chatSessionMapper.insert(session) > 0;
        if (!saved) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "会话创建失败");
        }
        return session;
    }

    /**
     * 回填会话标题（首条用户消息摘要）
     */
    public void fillTitleIfAbsent(ChatSession session, String firstUserMessage) {
        if (StringUtils.isNotBlank(session.getTitle())) {
            return;
        }
        ChatSession update = new ChatSession();
        update.setId(session.getId());
        update.setTitle(StringUtils.abbreviate(firstUserMessage, 64));
        chatSessionMapper.updateById(update);
    }

    private ChatSession requireSession(Object memoryId) {
        if (memoryId == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "会话 id 缺失");
        }
        ChatSession session = chatSessionMapper.selectOne(new QueryWrapper<ChatSession>()
                .eq("sessionKey", memoryId.toString()));
        if (session == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "会话不存在");
        }
        return session;
    }

    /**
     * 展示消息转 LangChain4j 消息（仅文本语义，UI 渲染足够）
     */
    private ChatMessage toLangChainMessage(ChatMessageEntity entity) {
        return switch (entity.getRole()) {
            case "user" -> dev.langchain4j.data.message.UserMessage.from(entity.getContent());
            default -> dev.langchain4j.data.message.AiMessage.from(entity.getContent());
        };
    }
}
