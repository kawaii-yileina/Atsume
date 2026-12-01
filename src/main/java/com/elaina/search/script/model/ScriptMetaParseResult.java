package com.elaina.search.script.model;

import java.util.List;

/**
 * 元数据解析结果。
 *
 * 只返回 null 无法告诉调用方“是没找到注释块、JSON 写错，还是字段缺失”，
 * 而 AI 生成需要这些具体原因才能自我修正，所以把结果和错误说明一起返回。
 *
 * @author elaina
 */
public record ScriptMetaParseResult(ScriptMeta meta, List<String> errors) {

    public ScriptMetaParseResult {
        errors = errors == null ? List.of() : List.copyOf(errors);
    }

    public boolean valid() {
        return meta != null && errors.isEmpty();
    }

    public static ScriptMetaParseResult ok(ScriptMeta meta) {
        return new ScriptMetaParseResult(meta, List.of());
    }

    public static ScriptMetaParseResult invalid(String error) {
        return new ScriptMetaParseResult(null, List.of(error));
    }
}
