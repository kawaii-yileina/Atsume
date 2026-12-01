package com.elaina.search.script.skill;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;

/**
 * 标准 {@code SKILL.md} 解析器：可选 YAML frontmatter（name/description）+ Markdown 正文。
 *兼容旧格式（无 frontmatter 的纯 Markdown）：name 取文件名、description 取首个正文段落。
 *
 * @author elaina
 */
public final class SkillMarkdown {

    private static final int DESCRIPTION_MAX = 120;

    private SkillMarkdown() {
    }

    public static Skill parse(String fallbackName, String raw) {
        String content = raw == null ? "" : raw.replace("\r\n", "\n");
        Map<String, String> frontmatter = new LinkedHashMap<>();
        String body = content;
        if (content.startsWith("---\n")) {
            int end = content.indexOf("\n---", 4);
            if (end > 0) {
                String block = content.substring(4, end);
                body = content.substring(end + 4);
                if (body.startsWith("\n")) {
                    body = body.substring(1);
                }
                for (String line : block.split("\n")) {
                    int idx = line.indexOf(':');
                    if (idx <= 0) {
                        continue;
                    }
                    String key = line.substring(0, idx).trim();
                    String value = line.substring(idx + 1).trim().replaceAll("^[\"']|[\"']$", "");
                    if (!key.isEmpty()) {
                        frontmatter.put(key, value);
                    }
                }
            }
        }
        body = body.trim();
        String name = StringUtils.defaultIfBlank(frontmatter.get("name"), fallbackName);
        String title = StringUtils.defaultIfBlank(firstHeading(body),
                StringUtils.defaultIfBlank(frontmatter.get("title"), name));
        String description = StringUtils.defaultIfBlank(frontmatter.get("description"), firstParagraph(body));
        return new Skill(name, title, description, body);
    }

    private static String firstHeading(String text) {
        for (String line : text.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("#")) {
                return trimmed.replaceAll("^#+\\s*", "").trim();
            }
        }
        return null;
    }

    private static String firstParagraph(String text) {
        for (String line : text.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("```")) {
                continue;
            }
            return trimmed.length() > DESCRIPTION_MAX ? trimmed.substring(0, DESCRIPTION_MAX) : trimmed;
        }
        return "";
    }
}
