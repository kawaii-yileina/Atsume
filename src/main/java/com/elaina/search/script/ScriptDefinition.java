package com.elaina.search.script;

import org.graalvm.polyglot.Source;

/**
 * 已装载的脚本定义：元数据 + 编译产物 + 来源
 *
 * @param meta     解析自脚本头部注释块的元数据
 * @param source   GraalVM Source（编译缓存，跨执行复用）
 * @param location 来源路径（classpath:scripts/xxx.js 或外部目录文件路径）
 * @author elaina
 */
public record ScriptDefinition(ScriptMeta meta, Source source, String location) {
}
