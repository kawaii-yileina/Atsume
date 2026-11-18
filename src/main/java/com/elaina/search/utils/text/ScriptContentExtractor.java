package com.elaina.search.utils.text;
import com.elaina.search.utils.security.ThinkTagUtils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 脚本内容提取工具：从 LLM 输出中抽出可执行脚本
 * 可复用：任何"让模型产出代码"的场景，模型常把代码包在 Markdown 代码块里。
 *
 * @author elaina
 */
public final class ScriptContentExtractor {

    /**
     * 匹配 ```js / ```javascript / ``` 代码块
     */
    private static final Pattern FENCED = Pattern.compile(
            "```(?:js|javascript|ecmascript)?\\s*\\n(.*?)```", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    private ScriptContentExtractor() {
    }

    /**
     * 提取脚本正文：先剥离推理模型内联的 think 块，优先取代码块内容，否则原样返回（去首尾空白）
     */
    public static String extract(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = ThinkTagUtils.stripLeadingThinkBlock(raw);
        if (cleaned == null) {
            return null;
        }
        Matcher matcher = FENCED.matcher(cleaned);
        if (matcher.find()) {
            return matcher.group(1).trim();
        }
        return cleaned.trim();
    }
}
