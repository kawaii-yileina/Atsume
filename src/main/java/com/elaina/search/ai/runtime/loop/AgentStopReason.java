package com.elaina.search.ai.runtime.loop;

/**
 * Agent 循环停止原因。
 *
 * @author elaina
 */
public enum AgentStopReason {

    /**
     * 模型在工具轮次预算内主动结束。
     */
    COMPLETED,

    /**
     * 工具轮次用尽后关闭工具，模型在收尾请求中给出结果。
     */
    FINALIZED,

    /**
     * 收尾请求仍然没有产出可用文本。
     */
    EMPTY_OUTPUT
}
