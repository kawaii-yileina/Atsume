package com.elaina.search.model.entity.chat;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 私聊消息。
 *
 * @author elaina
 */
@TableName("private_message")
@Data
public class PrivateMessage implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private String messageId;

    private Long fromUserId;

    private Long toUserId;

    private String content;

    private String type;

    private Integer isRead;

    private LocalDateTime createTime;

    @TableLogic
    private Integer isDelete;
}
