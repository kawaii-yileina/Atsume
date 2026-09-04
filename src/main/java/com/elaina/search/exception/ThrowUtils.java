package com.elaina.search.exception;

import com.elaina.search.common.ErrorCode;

/**
 * 断言工具：条件不满足时抛出业务异常
 *
 * @author elaina
 */
public final class ThrowUtils {

    private ThrowUtils() {
    }

    /**
     * 条件为真时抛出业务异常
     */
    public static void throwIf(boolean condition, ErrorCode errorCode) {
        if (condition) {
            throw new BusinessException(errorCode);
        }
    }

    public static void throwIf(boolean condition, ErrorCode errorCode, String message) {
        if (condition) {
            throw new BusinessException(errorCode, message);
        }
    }
}
