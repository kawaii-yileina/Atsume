package com.elaina.search.ai.trace;

/**
 * 模型调用的业务来源。
 *
 * 落库时使用 {@link #getValue()}，避免枚举改名后历史记录无法解释。
 *
 * @author elaina
 */
public enum LlmCallScopeType {

    SCRIPT_TASK("script_task", "脚本工坊任务"),

    CHAT("chat", "AI 助手会话"),

    SEARCH("search", "搜索增强"),

    UNKNOWN("unknown", "未标记来源");

    private final String value;

    private final String text;

    LlmCallScopeType(String value, String text) {
        this.value = value;
        this.text = text;
    }

    public String getValue() {
        return value;
    }

    public String getText() {
        return text;
    }
}
