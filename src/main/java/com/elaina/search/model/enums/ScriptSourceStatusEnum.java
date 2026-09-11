package com.elaina.search.model.enums;

import java.util.Arrays;

import lombok.Getter;

/**
 * 生效脚本源状态：禁用后不参与注册表装载与检索
 *
 * @author elaina
 */
@Getter
public enum ScriptSourceStatusEnum {

    ACTIVE("ACTIVE", "启用"),

    DISABLED("DISABLED", "禁用");

    private final String value;

    private final String text;

    ScriptSourceStatusEnum(String value, String text) {
        this.value = value;
        this.text = text;
    }

    public static ScriptSourceStatusEnum getEnumByValue(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        return Arrays.stream(values())
                .filter(item -> item.value.equals(value))
                .findFirst()
                .orElse(null);
    }
}
