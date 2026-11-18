package com.elaina.search.model.vo.chat;

import java.io.Serializable;
import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Data;

/**
 * 私聊会话摘要。
 *
 * @author elaina
 */
@Data
@Builder
public class ConversationVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long peerId;

    private String peerName;

    private String peerAvatar;

    private String lastContent;

    private LocalDateTime lastTime;

    private Long unreadCount;
}
