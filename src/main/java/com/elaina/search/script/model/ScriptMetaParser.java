package com.elaina.search.script.model;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.elaina.search.utils.text.JsonUtils;

/**
 * 脚本头部元数据解析器（{@code /* atsume-script {...} *&#47;} 注释块）
 * 注册表装载、修订落库、静态扫描共用同一解析逻辑，避免重复正则与解析漂移。
 *
 * @author elaina
 */
public final class ScriptMetaParser {

    /**
     * 脚本头部元数据注释块的正则（DOTALL 支持多行 JSON）
     */
    private static final Pattern META_PATTERN =
            Pattern.compile("/\\*\\s*atsume-script\\s*(\\{.*?})\\s*\\*/", Pattern.DOTALL);

    private ScriptMetaParser() {
    }

    /**
     * 解析元数据
     *
     * @param content 脚本全文
     * @return 缺少注释块返回 null；JSON 非法返回空元数据对象（由调用方按 name 是否为空决定拒绝）
     */
    public static ScriptMeta parse(String content) {
        if (content == null) {
            return null;
        }
        Matcher matcher = META_PATTERN.matcher(content);
        if (!matcher.find()) {
            return null;
        }
        try {
            ScriptMeta meta = JsonUtils.fromJson(matcher.group(1), ScriptMeta.class);
            return meta == null ? new ScriptMeta() : meta;
        } catch (RuntimeException e) {
            return new ScriptMeta();
        }
    }
}
