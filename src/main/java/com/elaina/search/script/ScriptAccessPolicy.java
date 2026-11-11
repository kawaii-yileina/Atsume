package com.elaina.search.script;

import com.elaina.search.model.context.SearchContext;

/**
 * 脚本可见性访问策略（A4.1 §9.9）
 * <p>公开源对所有人可见；私有源仅归属者与管理员可见；匿名仅公开源。</p>
 *
 * @author elaina
 */
public final class ScriptAccessPolicy {

    private ScriptAccessPolicy() {
    }

    /**
     * 判断当前上下文是否可访问该脚本
     */
    public static boolean canAccess(RegisteredScript script, SearchContext context) {
        if (script == null) {
            return false;
        }
        if (script.isPublic()) {
            return true;
        }
        if (context == null || context.isAnonymous()) {
            return false;
        }
        return context.admin()
                || (script.ownerUserId() != null && script.ownerUserId().equals(context.userId()));
    }
}
