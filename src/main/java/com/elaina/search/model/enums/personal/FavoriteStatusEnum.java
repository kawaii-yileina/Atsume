package com.elaina.search.model.enums.personal;

import java.util.Arrays;

import lombok.Getter;

/**
 * 收藏状态：沿用 Kazumi 的三分法，把“收藏”拆成想看、在看、看过。
 *
 * 存库使用小写值，前端直接展示 text；未知值统一按“想看”兜底，
 * 避免历史数据或手工改库导致整页收藏不可见。
 *
 * 放在 personal 子包，而不是继续往 model.enums 根包堆：
 * 根包已经达到架构守卫的 8 个类上限，个人域枚举单独成组更清晰。
 *
 * @author elaina
 */
@Getter
public enum FavoriteStatusEnum {

    WISH("wish", "想看"),

    WATCHING("watching", "在看"),

    WATCHED("watched", "看过");

    private final String value;

    private final String text;

    FavoriteStatusEnum(String value, String text) {
        this.value = value;
        this.text = text;
    }

    public static FavoriteStatusEnum getEnumByValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toLowerCase();
        return Arrays.stream(values())
                .filter(item -> item.value.equals(normalized))
                .findFirst()
                .orElse(null);
    }

    /**
     * 解析用户传入的状态；为空或非法时回落到“想看”，保证收藏动作不会因为状态缺失失败。
     */
    public static String resolve(String value) {
        FavoriteStatusEnum status = getEnumByValue(value);
        return status == null ? WISH.value : status.value;
    }
}
