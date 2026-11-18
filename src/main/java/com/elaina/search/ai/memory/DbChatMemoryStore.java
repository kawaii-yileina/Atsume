package com.elaina.search.ai.memory;

import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.mapper.ai.ChatMessageMapper;
import com.elaina.search.mapper.ai.ChatSessionMapper;
import com.elaina.search.model.entity.ai.ChatMessageEntity;
import com.elaina.search.model.entity.ai.ChatSession;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ChatMessageDeserializer;
import dev.langchain4j.data.message.ChatMessageSerializer;
import dev.langchain4j.data.message.UserMessage;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 数据库会话记忆存储（LangChain4j ChatMemoryStore 实现）
 * 双写设计：Agent 记忆本体整存整取于 chat_session.memory_state（LangChain4j 序列化格式）；
 * 展示消息逐条追加于 chat_message（UI 渲染 + 审计）。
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
        chatMessageMapper.delete(new LambdaQueryWrapper<ChatMessageEntity>()
                .eq(ChatMessageEntity::getSessionKey, session.getSessionKey()));
    }

    @Override
    public List<ChatMessage> getDisplayMessages(Object memoryId) {
        ChatSession session = requireSession(memoryId);
        return chatMessageMapper.selectList(new LambdaQueryWrapper<ChatMessageEntity>()
                        .eq(ChatMessageEntity::getSessionKey, session.getSessionKey())
                        .orderByAsc(ChatMessageEntity::getCreateTime, ChatMessageEntity::getId))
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
        // 只落纯文本内容：直接用 toString() 会把 "AiMessage { text=... }" 对象串写进库
        entity.setContent(StringUtils.abbreviate(extractText(message), 60000));
        chatMessageMapper.insert(entity);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void appendAiDisplayMessage(Object memoryId, String text, String blocksJson) {
        ChatSession session = requireSession(memoryId);
        ChatMessageEntity entity = new ChatMessageEntity();
        entity.setSessionKey(session.getSessionKey());
        entity.setRole("ai");
        entity.setContent(StringUtils.abbreviate(StringUtils.defaultString(text), 60000));
        entity.setBlocks(blocksJson);
        chatMessageMapper.insert(entity);
    }

    /**
     * 提取消息纯文本（按具体消息类型取值，兜底 toString）
     */
    private String extractText(ChatMessage message) {
        if (message instanceof AiMessage aiMessage) {
            return StringUtils.defaultString(aiMessage.text());
        }
        if (message instanceof UserMessage userMessage) {
            return StringUtils.defaultString(userMessage.singleText());
        }
        return message.toString();
    }

    /**
     * 确保会话存在（首次对话时惰性创建），并回填实体供后续操作
     */
    public ChatSession ensureSession(String sessionKey, Long userId) {
        ChatSession session = chatSessionMapper.selectOne(new LambdaQueryWrapper<ChatSession>()
                .eq(ChatSession::getSessionKey, sessionKey));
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
        ChatSession session = chatSessionMapper.selectOne(new LambdaQueryWrapper<ChatSession>()
                .eq(ChatSession::getSessionKey, memoryId.toString()));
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
