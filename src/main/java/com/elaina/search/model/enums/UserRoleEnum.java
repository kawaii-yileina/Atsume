package com.elaina.search.model.enums;

import java.util.Arrays;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;

import lombok.Getter;

/**
 * 用户角色枚举
 *
 * @author elaina
 */
@Getter
public enum UserRoleEnum {

    USER("user", "用户"),
    ADMIN("admin", "管理员");

    private final String value;

    private final String text;

    UserRoleEnum(String value, String text) {
        this.value = value;
        this.text = text;
    }

    public static UserRoleEnum getEnumByValue(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        return Arrays.stream(values())
                .filter(role -> role.value.equals(value))
                .findFirst()
                .orElse(null);
    }

    public static void validRole(String role) {
        if (getEnumByValue(role) == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "角色不合法");
        }
    }
}
