package com.elaina.search.script.model;

import java.util.regex.Pattern;

import org.graalvm.polyglot.Source;

/**
 * 已装载的脚本定义：元数据 + 编译产物 + 来源 + 原文
 *
 * @param meta     解析自脚本头部注释块的元数据
 * @param source   GraalVM Source（编译缓存，跨执行复用）
 * @param location 来源路径（classpath:scripts/xxx.js 或 db:script_source/1）
 * @param content  脚本原文（供 readScript 与审核台 diff；旧构造可能为 null）
 * @author elaina
 */
public record ScriptDefinition(ScriptMeta meta, Source source, String location, String content) {

    /**
     * detail 函数声明探测（图集详情用）：仅作候选筛选，真正执行仍由引擎校验
     */
    private static final Pattern DETAIL_DECLARATION = Pattern.compile("function\\s+detail\\s*\\(");

    /**
     * 兼容构造：无原文（仅执行场景）
     */
    public ScriptDefinition(ScriptMeta meta, Source source, String location) {
        this(meta, source, location, null);
    }

    /**
     * 脚本是否声明了 detail(url) 函数（图集详情可选能力）
     */
    public boolean declaresDetail() {
        return content != null && DETAIL_DECLARATION.matcher(content).find();
    }
}
