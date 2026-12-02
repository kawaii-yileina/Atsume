package com.elaina.search.ai.runtime.loop;

import java.util.List;

import com.elaina.search.ai.runtime.context.CharRatioTokenEstimator;
import com.elaina.search.ai.runtime.context.compaction.ContextCompactor;
import com.elaina.search.ai.runtime.context.ToolResult;
import com.elaina.search.ai.runtime.context.ToolResultPolicy;
import com.elaina.search.ai.runtime.context.compaction.TurnWindowContextCompactor;
import com.elaina.search.ai.runtime.usage.TaskTokenBudget;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.model.chat.ChatModel;
import lombok.Builder;
import lombok.Getter;

/**
 * Agent 循环请求。
 *
 * 循环本身不依赖具体业务：模型、初始消息、工具、上下文压缩、工具结果策略和预算都由调用方注入。
 *
 * @author elaina
 */
@Getter
@Builder
public class AgentLoopRequest {

    /**
     * 聊天模型，必填。
     */
    private final ChatModel chatModel;

    /**
     * 初始消息（系统提示 + 用户指令），必填。
     */
    private final List<ChatMessage> initialMessages;

    /**
     * 可调用工具。
     */
    @Builder.Default
    private final List<AgentTool> tools = List.of();

    /**
     * 允许提供工具的轮次；用尽后关闭工具并追加一次收尾请求。
     */
    @Builder.Default
    private final int maxToolSteps = 10;

    /**
     * 上下文 token 上限；小于等于 0 表示不按 token 压缩。
     */
    @Builder.Default
    private final int contextMaxTokens = 0;

    /**
     * 最多保留的对话轮数；小于等于 0 表示不按轮数压缩。
     */
    @Builder.Default
    private final int contextMaxTurns = 0;

    /**
     * 最近多少个工具结果保持原样。
     */
    @Builder.Default
    private final int retainRecentToolResults = 2;

    @Builder.Default
    private final ContextCompactor compactor =
            new TurnWindowContextCompactor(new CharRatioTokenEstimator());

    @Builder.Default
    private final ToolResultPolicy toolResultPolicy =
            request -> ToolResult.untouched(request == null ? "" : request.content());

    /**
     * 工具结果落盘隔离范围，通常为任务 id。
     */
    @Builder.Default
    private final String spillScope = "default";

    /**
     * 任务 token 预算；不传表示不限制。
     */
    @Builder.Default
    private final TaskTokenBudget budget = new TaskTokenBudget(TaskTokenBudget.UNLIMITED);

    /**
     * 工具轮次用尽后追加的收尾指令。
     */
    @Builder.Default
    private final String finalizationInstruction =
            "工具轮次已用完。请基于已经获得的信息直接给出最终结果，不要再请求任何工具。";

    @Builder.Default
    private final AgentLoopListener listener = new AgentLoopListener() {
    };
}
