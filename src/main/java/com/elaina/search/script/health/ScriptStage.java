package com.elaina.search.script.health;

/**
 * 脚本执行阶段：健康统计按阶段分开，避免“详情失败”把搜索源整体判死。
 *
 * @author elaina
 */
public enum ScriptStage {
    SEARCH,
    DETAIL,
    PLAYBACK
}
