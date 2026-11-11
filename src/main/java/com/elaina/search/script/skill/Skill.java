package com.elaina.search.script.skill;

/**
 * 技能条目（A4.1 §9.6）：分级知识库中的一篇，支持标准 {@code SKILL.md} 格式
 *
 * @param name        技能唯一标识（frontmatter name，缺省取文件名/目录名）
 * @param title       标题（首个 Markdown 一级标题，缺省取 name）
 * @param description 一句话描述（frontmatter description，缺省取首个正文段落）
 * @param content     技能正文（已剥离 frontmatter）
 * @author elaina
 */
public record Skill(String name, String title, String description, String content) {
}
