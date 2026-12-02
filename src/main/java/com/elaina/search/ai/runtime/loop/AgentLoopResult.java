package com.elaina.search.ai.runtime.loop;

import com.elaina.search.ai.runtime.usage.ModelUsage;

import dev.langchain4j.model.output.FinishReason;

/**
 * Agent 循环结果。
 *
 * @param content      最终文本
 * @param usage        本次循环累计真实用量
 * @param modelCalls   模型调用次数
 * @param toolCalls    工具调用次数
 * @param stopReason   停止原因
 * @param finishReason 最后一次模型调用的结束原因，用于识别输出被长度截断
 * @author elaina
 */
public record AgentLoopResult(String content, ModelUsage usage, int modelCalls,
                              int toolCalls, AgentStopReason stopReason,
                              FinishReason finishReason) {
}
