package com.elaina.search.model.enums;

import java.util.Arrays;

import lombok.Getter;

/**
 * 脚本开发任务类型：新建源 / 修复失效源
 *
 * @author elaina
 */
@Getter
public enum ScriptDevKindEnum {

    NEW("NEW", "新建源"),

    FIX("FIX", "修复源");

    private final String value;

    private final String text;

    ScriptDevKindEnum(String value, String text) {
        this.value = value;
        this.text = text;
    }

    public static ScriptDevKindEnum getEnumByValue(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        return Arrays.stream(values())
                .filter(item -> item.value.equals(value))
                .findFirst()
                .orElse(null);
    }
}
