package com.elaina.search.script.model;

import com.elaina.search.model.enums.ScriptVisibilityEnum;

/**
 * 已注册脚本（A4.1 §9.9）：定义 + 归属 + 可见性 + 来源
 *
 * @param definition  脚本定义（元数据 + 编译产物 + 位置）
 * @param ownerUserId 归属用户（内置源为 null）
 * @param visibility  可见性
 * @param origin      存储来源标识（classpath/file/db）
 * @author elaina
 */
public record RegisteredScript(ScriptDefinition definition, Long ownerUserId,
                               ScriptVisibilityEnum visibility, String origin) {

    public boolean isPublic() {
        return visibility == ScriptVisibilityEnum.PUBLIC;
    }
}
