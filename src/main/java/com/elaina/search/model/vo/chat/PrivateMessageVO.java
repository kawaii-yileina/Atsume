package com.elaina.search.model.vo.chat;

import java.io.Serializable;
import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Data;

/**
 * 私聊消息展示对象。
 *
 * @author elaina
 */
@Data
@Builder
public class PrivateMessageVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private Long fromUserId;

    private Long toUserId;

    private String content;

    private LocalDateTime createTime;

    private Boolean fromMe;
}
