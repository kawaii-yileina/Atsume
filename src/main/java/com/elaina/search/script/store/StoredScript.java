package com.elaina.search.script.store;

import com.elaina.search.model.enums.ScriptVisibilityEnum;

/**
 * 存储层返回的脚本原文（未编译）
 *
 * @param content     脚本全文
 * @param location    来源位置（日志/展示）
 * @param ownerUserId 归属用户（内置源为 null）
 * @param visibility  可见性
 * @author elaina
 */
public record StoredScript(String content, String location, Long ownerUserId,
                           ScriptVisibilityEnum visibility) {
}
