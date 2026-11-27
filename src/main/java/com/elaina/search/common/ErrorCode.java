package com.elaina.search.common;

import lombok.Getter;

/**
 * 错误码枚举
 *
 * @author elaina
 */
@Getter
public enum ErrorCode {

    SUCCESS(0, "ok"),
    PARAMS_ERROR(40000, "请求参数错误"),
    UNAUTHORIZED_ERROR(40100, "本地接口未授权"),
    FORBIDDEN_ERROR(40301, "禁止访问"),
    VERIFICATION_REQUIRED(40302, "需要人机验证"),
    NOT_FOUND_ERROR(40400, "请求数据不存在"),
    TOO_MANY_REQUEST_ERROR(42900, "请求过于频繁，请稍后重试"),
    SYSTEM_ERROR(50000, "系统内部异常"),
    OPERATION_ERROR(50001, "操作失败");

    private final int code;

    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }

    /**
     * 判断错误码是否为客户端（业务）错误码（4 开头）
     */
    public boolean isClientError() {
        return code >= 40000 && code < 50000;
    }

    /**
     * 根据数值反查错误码，未匹配时归一为系统异常
     */
    public static ErrorCode fromCode(int code) {
        for (ErrorCode errorCode : values()) {
            if (errorCode.code == code) {
                return errorCode;
            }
        }
        return SYSTEM_ERROR;
    }

    @Override
    public String toString() {
        return code + ": " + message;
    }
}
