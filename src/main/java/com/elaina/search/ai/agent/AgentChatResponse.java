package com.elaina.search.ai.agent;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Agent 对话响应：回复文本 + 本轮产生的结构化结果块（前端渲染卡片）
 *
 * @author elaina
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AgentChatResponse {

    /**
     * ai | fallback（AI 未启用时的普通回复）
     */
    private String mode;

    private String reply;

    /**
     * 本轮工具产生的结果块（type 与数据源类型一致）
     */
    private List<ResultBlock> resultBlocks;

    /**
     * 结构化结果块（type: post/user/picture/web...）
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ResultBlock {
        private String type;
        private List<?> items;
    }
}
