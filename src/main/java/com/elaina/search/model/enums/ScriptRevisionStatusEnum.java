package com.elaina.search.model.enums;

import java.util.Arrays;

import lombok.Getter;

/**
 * 脚本修订版本状态（对应 §9.5 状态机）
 * 中间失败态保留该轮报告，便于 AI 下一轮修订引用具体错误；终态 APPLIED/REJECTED 由人工动作触发。
 *
 * @author elaina
 */
@Getter
public enum ScriptRevisionStatusEnum {

    DRAFT("DRAFT", "已生成"),

    STATIC_FAILED("STATIC_FAILED", "静态扫描未通过"),

    AI_REJECTED("AI_REJECTED", "AI 安全审核未通过"),

    TEST_FAILED("TEST_FAILED", "沙箱实测未通过"),

    PAGINATION_FAILED("PAGINATION_FAILED", "分页验收未通过"),

    QUALITY_FAILED("QUALITY_FAILED", "质量校验未通过"),

    READY_TO_APPLY("READY_TO_APPLY", "待启用（私有）"),

    PENDING_ADMIN("PENDING_ADMIN", "待管理员审核（公开）"),

    APPLIED("APPLIED", "已生效"),

    REJECTED("REJECTED", "已驳回"),

    FAILED("FAILED", "流水线失败（超轮次）"),

    SUPERSEDED("SUPERSEDED", "已被后续轮次取代");

    private final String value;

    private final String text;

    ScriptRevisionStatusEnum(String value, String text) {
        this.value = value;
        this.text = text;
    }

    public static ScriptRevisionStatusEnum getEnumByValue(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        return Arrays.stream(values())
                .filter(item -> item.value.equals(value))
                .findFirst()
                .orElse(null);
    }
}
