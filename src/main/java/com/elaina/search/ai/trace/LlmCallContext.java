package com.elaina.search.ai.trace;

/**
 * 模型调用归属：调用来自哪个任务、哪一轮、哪一步、哪个会话。
 *
 * 字段全部可空：聊天、重排这类调用没有脚本任务可以关联，监听器仍会记录调用本身。
 *
 * @author elaina
 */
public record LlmCallContext(LlmCallScopeType type, Long taskId, Long revisionId,
                             Integer roundNo, String stepId, String sessionKey) {

    public static final LlmCallContext NONE =
            new LlmCallContext(LlmCallScopeType.UNKNOWN, null, null, null, null, null);

    public LlmCallContext {
        type = type == null ? LlmCallScopeType.UNKNOWN : type;
    }

    /**
     * 脚本工坊任务作用域；生成阶段还没有修订 ID，修复阶段再补充。
     */
    public static LlmCallContext scriptTask(Long taskId, Integer roundNo) {
        return new LlmCallContext(LlmCallScopeType.SCRIPT_TASK, taskId, null, roundNo, null, null);
    }

    /**
     * AI 助手会话作用域。
     */
    public static LlmCallContext chat(String sessionKey) {
        return new LlmCallContext(LlmCallScopeType.CHAT, null, null, null, null, sessionKey);
    }

    /**
     * 搜索增强作用域；没有具体业务对象，只用于区分来源。
     */
    public static LlmCallContext search() {
        return new LlmCallContext(LlmCallScopeType.SEARCH, null, null, null, null, null);
    }

    public LlmCallContext withRevision(Long revisionId) {
        return new LlmCallContext(type, taskId, revisionId, roundNo, stepId, sessionKey);
    }

    public LlmCallContext withStep(Integer roundNo, String stepId) {
        return new LlmCallContext(type, taskId, revisionId, roundNo, stepId, sessionKey);
    }
}
