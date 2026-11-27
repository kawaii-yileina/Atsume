package com.elaina.search.script.skill;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.elaina.search.config.script.ScriptProperties;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 技能库测试：classpath 内置技能 + 外部标准 SKILL.md 目录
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
        assertTrue(provider.get("script-contract").get().content().contains("atsume-script"));
        assertTrue(provider.get("not-exist").isEmpty());
    }

    @Test
    @DisplayName("装载外部标准 SKILL.md 目录：name/description 来自 frontmatter")
    void should_load_external_skill_dir(@TempDir Path tempDir) throws Exception {
        Path skillDir = tempDir.resolve("my-skill");
        Files.createDirectories(skillDir);
        Files.writeString(skillDir.resolve("SKILL.md"), """
                ---
                name: my-skill
                description: 外部技能描述
                ---
                # 我的技能
                正文
                """, StandardCharsets.UTF_8);

        ScriptProperties properties = new ScriptProperties();
        properties.setSkillDirs(List.of(tempDir.toString()));
        ClasspathSkillProvider provider = new ClasspathSkillProvider(properties);
        provider.load();

        assertTrue(provider.get("my-skill").isPresent());
        assertEquals("外部技能描述", provider.get("my-skill").get().description());
        assertEquals("我的技能", provider.get("my-skill").get().title());
    }
}
