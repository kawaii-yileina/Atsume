package com.elaina.search.constant;

/**
 * 用户模块常量
 *
 * @author elaina
 */
public final class UserConstant {

    private UserConstant() {
    }

    public static final String USER_LOGIN_STATE = "userLoginState";

    public static final String DEFAULT_ROLE = "user";

    public static final int ACCOUNT_MIN_LENGTH = 4;
    public static final int ACCOUNT_MAX_LENGTH = 32;
    public static final int PASSWORD_MIN_LENGTH = 8;
    public static final int PASSWORD_MAX_LENGTH = 32;
}
