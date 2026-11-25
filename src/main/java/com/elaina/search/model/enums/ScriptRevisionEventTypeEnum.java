package com.elaina.search.model.enums;

import java.util.Arrays;

import lombok.Getter;

/**
 * 脚本修订审计事件类型（§9.3 L8：每步落一行，可审计）
 *
 * @author elaina
 */
@Getter
public enum ScriptRevisionEventTypeEnum {

    GENERATE("GENERATE", "生成脚本"),

    STATIC("STATIC", "静态扫描"),

    AI_REVIEW("AI_REVIEW", "AI 安全审核"),

    TEST("TEST", "沙箱实测"),

    TEST_KEYWORD("TEST_KEYWORD", "关键词探测"),

    PAGINATION("PAGINATION", "分页检查"),

    QUALITY("QUALITY", "质量校验"),

    REVISE("REVISE", "修订"),

    APPLY("APPLY", "启用生效"),

    REQUEST_PUBLIC("REQUEST_PUBLIC", "申请公开"),

    ADMIN_APPROVE("ADMIN_APPROVE", "管理员放行"),

    ADMIN_REJECT("ADMIN_REJECT", "管理员驳回"),

    DISABLE("DISABLE", "禁用"),

    ENABLE("ENABLE", "启用");

    private final String value;

    private final String text;

    ScriptRevisionEventTypeEnum(String value, String text) {
        this.value = value;
        this.text = text;
    }

    public static ScriptRevisionEventTypeEnum getEnumByValue(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        return Arrays.stream(values())
                .filter(item -> item.value.equals(value))
                .findFirst()
                .orElse(null);
    }
}
