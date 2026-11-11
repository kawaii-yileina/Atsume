package com.elaina.search.model.context;

/**
 * 搜索上下文（A4.1 §9.9）：显式传递当前用户，**绝不使用 ThreadLocal**（规避异步丢上下文）
 *
 * @param userId 当前登录用户 id；匿名时为 null
 * @param admin  是否管理员（管理员可见全部源）
 * @author elaina
 */
public record SearchContext(Long userId, boolean admin) {

    private static final SearchContext ANONYMOUS = new SearchContext(null, false);

    /**
     * 匿名上下文：仅可见公开源
     */
    public static SearchContext anonymous() {
        return ANONYMOUS;
    }

    /**
     * 普通登录用户上下文
     */
    public static SearchContext of(Long userId) {
        return userId == null ? ANONYMOUS : new SearchContext(userId, false);
    }

    /**
     * 指定角色上下文
     */
    public static SearchContext of(Long userId, boolean admin) {
        return new SearchContext(userId, admin);
    }

    public boolean isAnonymous() {
        return userId == null;
    }
}
