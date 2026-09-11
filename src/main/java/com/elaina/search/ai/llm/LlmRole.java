package com.elaina.search.ai.llm;

/**
 * LLM 角色（A4.1 §9.1）：生成 / 审核 / 质量各自可配模型，互相隔离避免"自己审自己"
 *
 * @author elaina
 */
public enum LlmRole {

    DOCTOR("doctor", "脚本生成/修订"),

    REVIEWER("reviewer", "独立安全审核"),

    QUALITY("quality", "质量/相关性评估");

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
}
