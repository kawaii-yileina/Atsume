package com.elaina.search.model.enums;

import java.util.Arrays;

import lombok.Getter;

/**
 * 脚本开发任务状态
 *
 * @author elaina
 */
@Getter
public enum ScriptDevTaskStatusEnum {

    QUEUED("QUEUED", "排队中"),

    RUNNING("RUNNING", "执行中"),

    SUCCEEDED("SUCCEEDED", "已产出可用脚本"),

    SUCCEEDED_WITH_WARNING("SUCCEEDED_WITH_WARNING", "已产出脚本（有未验证项）"),

    FAILED("FAILED", "失败"),

    CANCELED("CANCELED", "已取消");

    private final String value;

    private final String text;

    ScriptDevTaskStatusEnum(String value, String text) {
        this.value = value;
        this.text = text;
    }

    public static ScriptDevTaskStatusEnum getEnumByValue(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        return Arrays.stream(values())
                .filter(item -> item.value.equals(value))
                .findFirst()
                .orElse(null);
    }
}
