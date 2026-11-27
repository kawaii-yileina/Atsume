package com.elaina.search.script.model;

/**
 * 已注册脚本：定义 + 存储来源。
 *
 * 桌面版本机单用户，所有脚本直接可用，记录只保留定义与存储来源。
 *
 * @param definition 脚本定义（元数据 + 编译产物 + 位置）
 * @param origin     存储来源标识（classpath/file/db）
 * @author elaina
 */
public record RegisteredScript(ScriptDefinition definition, String origin) {
}
