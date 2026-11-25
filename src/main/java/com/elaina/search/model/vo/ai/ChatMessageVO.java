package com.elaina.search.model.vo.ai;

import java.io.Serializable;
import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Getter;

/**
 * AI 对话展示消息，供前端渲染历史记录与结果卡片。
 *
 * @author elaina
 */
@Getter
@Builder
public class ChatMessageVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * user / ai
     */
    private String role;

    private String content;

    /**
     * AI 消息附带的结构化结果块 JSON，前端解析后渲染卡片。
     */
    private String blocks;

    private LocalDateTime createTime;
}
