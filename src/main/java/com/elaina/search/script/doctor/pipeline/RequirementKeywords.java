package com.elaina.search.script.doctor.pipeline;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;

/**
 * 从用户需求描述里提取明确写出的关键词。
 *
 * 只取成对引号里的内容，避免把整句中文拆成无意义的关键词。
 * 沙箱实测和分页验收共用同一套提取规则。
 *
 * @author elaina
 */
public final class RequirementKeywords {

    /**
     * 引号包裹的短文本；限制 2～40 字符，过滤掉整段说明
     */
    private static final Pattern QUOTED = Pattern.compile("[「“\"'`]([^」”\"'`\\n]{2,40})[」”\"'`]");

    private static final int MAX_KEYWORDS = 3;

    private RequirementKeywords() {
    }

    public static List<String> extract(String requirement) {
        if (StringUtils.isBlank(requirement)) {
            return List.of();
        }
        List<String> keywords = new ArrayList<>();
        Matcher matcher = QUOTED.matcher(requirement);
        while (matcher.find() && keywords.size() < MAX_KEYWORDS) {
            String keyword = matcher.group(1).trim();
            if (StringUtils.isNotBlank(keyword)) {
                keywords.add(keyword);
            }
        }
        return keywords;
    }
}
