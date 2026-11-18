package com.elaina.search.model.entity.ai;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * AI 会话消息实体（UI 展示 + 审计；Agent 记忆本体在 ChatSession.memoryState）
 *
 * @author elaina
 */
@TableName(value = "chat_message")
@Data
public class ChatMessageEntity implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private String sessionKey;

    /**
     * user / ai
     */
    private String role;

    private String content;

    /**
     * AI 消息附带结果块 JSON（前端刷新后仍可渲染结果卡片）
     */
    private String blocks;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
