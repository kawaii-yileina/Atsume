package com.elaina.search.script.store;

/**
 * 从某个存储读取到的脚本文本及其位置。
 *
 * @param content  脚本全文
 * @param location 来源位置（classpath: 或文件路径）
 * @author elaina
 */
public record StoredScript(String content, String location) {
}
