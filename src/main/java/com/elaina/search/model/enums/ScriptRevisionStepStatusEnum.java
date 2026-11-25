package com.elaina.search.model.enums;

import java.util.Arrays;

import lombok.Getter;

/**
 * 工作流步骤结果状态（落库到 script_revision_step.status）。
 *
 * 与具体步骤的业务结果（如 SAFE / UNSAFE / LOW）分开：
 * 业务结果写在事件和时间线里，这里只表达步骤整体是否通过。
 *
 * @author elaina
 */
@Getter
public enum ScriptRevisionStepStatusEnum {

    RUNNING("RUNNING", "执行中"),

    PASS("PASS", "通过"),

    SKIP("SKIP", "跳过"),

    FAIL("FAIL", "未通过"),

    ABORTED("ABORTED", "已中止");

    private final String value;

    private final String text;

    ScriptRevisionStepStatusEnum(String value, String text) {
        this.value = value;
        this.text = text;
    }

    public static ScriptRevisionStepStatusEnum getEnumByValue(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        return Arrays.stream(values())
                .filter(item -> item.value.equals(value))
                .findFirst()
                .orElse(null);
    }
}
