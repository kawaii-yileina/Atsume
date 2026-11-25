package com.elaina.search.ai.llm;

/**
 * LLM 角色（A4.1 §9.1）：生成 / 审核 / 质量各自可配模型，互相隔离避免"自己审自己"
 *
 * @author elaina
 */
public enum LlmRole {

    AGENT("agent", "AI 助手对话"),

    DOCTOR("doctor", "脚本生成/修订"),

    REVIEWER("reviewer", "独立安全审核"),

    QUALITY("quality", "质量/相关性评估"),

    RERANKER("reranker", "网页搜索结果排序");

    private final String value;

    private final String text;

    LlmRole(String value, String text) {
        this.value = value;
        this.text = text;
    }

    public String getValue() {
        return value;
    }

    public String getText() {
        return text;
    }

    /**
     * 按配置值解析角色，未知值返回 null。
     */
    public static LlmRole fromValue(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim().toLowerCase();
        for (LlmRole role : values()) {
            if (role.value.equals(normalized)) {
                return role;
            }
        }
        return null;
    }
}
