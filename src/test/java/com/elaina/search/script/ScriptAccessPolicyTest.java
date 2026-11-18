package com.elaina.search.script;
import com.elaina.search.script.model.RegisteredScript;
import com.elaina.search.script.model.ScriptAccessPolicy;

import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.enums.ScriptVisibilityEnum;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 脚本可见性访问策略测试（A4.1 §9.9）
 *
 * @author elaina
 */
class ScriptAccessPolicyTest {

    private static RegisteredScript script(ScriptVisibilityEnum visibility, Long owner) {
        return new RegisteredScript(null, owner, visibility, "test");
    }

    @Test
    @DisplayName("公开源：匿名/登录/管理员均可访问")
    void public_visible_to_all() {
        RegisteredScript pub = script(ScriptVisibilityEnum.PUBLIC, 1L);
        assertTrue(ScriptAccessPolicy.canAccess(pub, SearchContext.anonymous()));
        assertTrue(ScriptAccessPolicy.canAccess(pub, SearchContext.of(2L)));
        assertTrue(ScriptAccessPolicy.canAccess(pub, SearchContext.of(2L, true)));
    }

    @Test
    @DisplayName("私有源：仅归属者与管理员可访问，匿名与他人不可")
    void private_only_owner_and_admin() {
        RegisteredScript priv = script(ScriptVisibilityEnum.PRIVATE, 7L);
        assertFalse(ScriptAccessPolicy.canAccess(priv, SearchContext.anonymous()));
        assertFalse(ScriptAccessPolicy.canAccess(priv, SearchContext.of(8L)));
        assertTrue(ScriptAccessPolicy.canAccess(priv, SearchContext.of(7L)));
        assertTrue(ScriptAccessPolicy.canAccess(priv, SearchContext.of(8L, true)));
    }

    @Test
    @DisplayName("空脚本一律拒绝")
    void null_script_denied() {
        assertFalse(ScriptAccessPolicy.canAccess(null, SearchContext.of(1L)));
    }
}
