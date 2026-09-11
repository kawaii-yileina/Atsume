package com.elaina.search.script.skill;

/**
 * 技能条目（A4.1 §9.6）：分级知识库中的一篇（SKILL.md 格式）
 *
 * @param name    技能名（文件名，不含扩展名）
 * @param title   标题（首个 Markdown 一级标题）
 * @param content 全文
 * @author elaina
 */
public record Skill(String name, String title, String content) {
}
