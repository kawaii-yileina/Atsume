package com.elaina.search.model.enums;

import java.util.Arrays;

import lombok.Getter;

/**
 * 脚本源可见性：私有仅本人与管理员可用，公开须管理员审核后全员可用
 *
 * @author elaina
 */
@Getter
public enum ScriptVisibilityEnum {

    PRIVATE("PRIVATE", "私有"),

    PUBLIC("PUBLIC", "公开");

    private final String value;

    private final String text;

    ScriptVisibilityEnum(String value, String text) {
        this.value = value;
        this.text = text;
    }

    public static ScriptVisibilityEnum getEnumByValue(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        return Arrays.stream(values())
                .filter(item -> item.value.equals(value))
                .findFirst()
                .orElse(null);
    }
}
