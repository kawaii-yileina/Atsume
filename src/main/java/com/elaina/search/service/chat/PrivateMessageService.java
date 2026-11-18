package com.elaina.search.service.chat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.manager.RateLimiterManager;
import com.elaina.search.mapper.chat.PrivateMessageMapper;
import com.elaina.search.model.dto.chat.SendMessageRequest;
import com.elaina.search.model.entity.chat.PrivateMessage;
import com.elaina.search.model.entity.user.User;
import com.elaina.search.model.vo.chat.ConversationVO;
import com.elaina.search.model.vo.chat.PrivateMessageVO;
import com.elaina.search.service.user.UserService;

import cn.hutool.core.util.StrUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 私聊消息：HTTP 发信、数据库持久化、未读统计，前端轮询获取新消息。
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class PrivateMessageService {

    private final PrivateMessageMapper messageMapper;

    private final UserService userService;

    private final RateLimiterManager rateLimiterManager;

    public PrivateMessageVO send(long fromUserId, SendMessageRequest request) {
        long toUserId = request.getToUserId();
        ThrowUtils.throwIf(toUserId == fromUserId, ErrorCode.PARAMS_ERROR, "不能给自己发私信");
        User receiver = userService.getById(toUserId);
        ThrowUtils.throwIf(receiver == null, ErrorCode.NOT_FOUND_ERROR, "收信人不存在");
        String content = StrUtil.trim(request.getContent());
        ThrowUtils.throwIf(StrUtil.isBlank(content), ErrorCode.PARAMS_ERROR, "消息内容不能为空");
        ThrowUtils.throwIf(content.length() > 2000, ErrorCode.PARAMS_ERROR, "消息最多 2000 字");
        rateLimiterManager.checkRate(String.valueOf(fromUserId), "message-send-user", 3.0);
        // 私聊只保存纯文本，剔除控制字符；前端仍会按文本插值展示
        content = content.replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", "");

        PrivateMessage message = new PrivateMessage();
        message.setMessageId(UUID.randomUUID().toString());
        message.setFromUserId(fromUserId);
        message.setToUserId(toUserId);
        message.setContent(content);
        message.setType("TEXT");
        message.setIsRead(0);
        message.setCreateTime(LocalDateTime.now());
        ThrowUtils.throwIf(messageMapper.insert(message) <= 0, ErrorCode.SYSTEM_ERROR, "消息发送失败");
        return toVO(message, fromUserId);
    }

    public List<ConversationVO> listConversations(long userId) {
        List<PrivateMessage> messages = messageMapper.selectList(
                new LambdaQueryWrapper<PrivateMessage>()
                        .and(w -> w.eq(PrivateMessage::getFromUserId, userId)
                                .or().eq(PrivateMessage::getToUserId, userId))
                        .orderByDesc(PrivateMessage::getCreateTime)
                        .last("limit 1000"));
        Map<Long, Long> unread = unreadByPeer(userId);
        Map<Long, ConversationVO> conversations = new LinkedHashMap<>();
        for (PrivateMessage message : messages) {
            long peerId = message.getFromUserId() == userId
                    ? message.getToUserId() : message.getFromUserId();
            if (conversations.containsKey(peerId)) {
                continue;
            }
            User peer = userService.getById(peerId);
            conversations.put(peerId, ConversationVO.builder()
                    .peerId(peerId)
                    .peerName(peer == null ? "用户" + peerId : peer.getUserName())
                    .peerAvatar(peer == null ? null : peer.getUserAvatar())
                    .lastContent(message.getContent())
                    .lastTime(message.getCreateTime())
                    .unreadCount(unread.getOrDefault(peerId, 0L))
                    .build());
        }
        return new ArrayList<>(conversations.values());
    }

    public List<PrivateMessageVO> listMessages(long userId, long peerId, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 100);
        List<PrivateMessage> messages = messageMapper.selectList(
                new LambdaQueryWrapper<PrivateMessage>()
                        .and(w -> w.and(x -> x.eq(PrivateMessage::getFromUserId, userId)
                                        .eq(PrivateMessage::getToUserId, peerId))
                                .or(x -> x.eq(PrivateMessage::getFromUserId, peerId)
                                        .eq(PrivateMessage::getToUserId, userId)))
                        .orderByDesc(PrivateMessage::getCreateTime)
                        .orderByDesc(PrivateMessage::getId)
                        .last("limit " + safeLimit));
        messages.sort(Comparator.comparing(PrivateMessage::getCreateTime)
                .thenComparing(PrivateMessage::getId));
        return messages.stream().map(item -> toVO(item, userId)).toList();
    }

    public long unreadCount(long userId) {
        return messageMapper.selectCount(new LambdaQueryWrapper<PrivateMessage>()
                .eq(PrivateMessage::getToUserId, userId)
                .eq(PrivateMessage::getIsRead, 0));
    }

    public void markRead(long userId, long peerId, Long minId, Long maxId) {
        LambdaUpdateWrapper<PrivateMessage> update = new LambdaUpdateWrapper<PrivateMessage>()
                .eq(PrivateMessage::getToUserId, userId)
                .eq(PrivateMessage::getFromUserId, peerId)
                .eq(PrivateMessage::getIsRead, 0);
        if (minId != null) {
            update.ge(PrivateMessage::getId, minId);
        }
        if (maxId != null) {
            update.le(PrivateMessage::getId, maxId);
        }
        update.set(PrivateMessage::getIsRead, 1);
        messageMapper.update(null, update);
    }

    private Map<Long, Long> unreadByPeer(long userId) {
        List<PrivateMessage> unread = messageMapper.selectList(
                new LambdaQueryWrapper<PrivateMessage>()
                        .eq(PrivateMessage::getToUserId, userId)
                        .eq(PrivateMessage::getIsRead, 0));
        Map<Long, Long> result = new LinkedHashMap<>();
        for (PrivateMessage message : unread) {
            result.merge(message.getFromUserId(), 1L, Long::sum);
        }
        return result;
    }

    private PrivateMessageVO toVO(PrivateMessage message, long viewerId) {
        return PrivateMessageVO.builder()
                .id(message.getId())
                .fromUserId(message.getFromUserId())
                .toUserId(message.getToUserId())
                .content(message.getContent())
                .createTime(message.getCreateTime())
                .fromMe(message.getFromUserId() == viewerId)
                .build();
    }
}
