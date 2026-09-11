package com.elaina.search.script.skill;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * classpath 技能库测试
 *
 * @author elaina
 */
class ClasspathSkillProviderTest {

    @Test
    @DisplayName("装载内置技能库，含脚本契约，按名可取")
    void should_load_builtin_skills() {
        ClasspathSkillProvider provider = new ClasspathSkillProvider();
        provider.load();
        assertFalse(provider.list().isEmpty());
        assertTrue(provider.get("script-contract").isPresent());
        assertTrue(provider.get("script-contract").get().content().contains("nexus-script"));
        assertTrue(provider.get("not-exist").isEmpty());
    }
}
