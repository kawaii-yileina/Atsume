package com.elaina.search.script.skill;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * SKILL.md 解析测试：frontmatter 与纯 Markdown 两种格式
 *
 * @author elaina
 */
class SkillMarkdownTest {

    @Test
    @DisplayName("标准 SKILL.md：解析 frontmatter 的 name/description，正文剥离 frontmatter")
    void should_parse_frontmatter() {
        String raw = """
                ---
                name: detective
                description: 侦探证据链玩法
                ---
                # 侦探技能
                正文内容
                """;
        Skill skill = SkillMarkdown.parse("fallback", raw);
        assertEquals("detective", skill.name());
        assertEquals("侦探技能", skill.title());
        assertEquals("侦探证据链玩法", skill.description());
        assertFalse(skill.content().contains("---"));
        assertTrue(skill.content().startsWith("# 侦探技能"));
    }

    @Test
    @DisplayName("旧版纯 Markdown：name 取回退名，title/description 从正文推导")
    void should_parse_plain_markdown() {
        String raw = """
                # Booru JSON API
                booru 通用说明，关键词即标签。
                """;
        Skill skill = SkillMarkdown.parse("booru-api", raw);
        assertEquals("booru-api", skill.name());
        assertEquals("Booru JSON API", skill.title());
        assertEquals("booru 通用说明，关键词即标签。", skill.description());
    }
}
