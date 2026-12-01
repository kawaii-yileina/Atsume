package com.elaina.search.script.doctor.profile;

import com.elaina.search.model.enums.ScriptDevKindEnum;

/**
 * 站点探查请求。
 *
 * 探查只关心“看哪个站点、为哪种任务看”，不依赖生成阶段的数据结构，
 * 便于单独测试探查器或被其他开发流程复用。
 *
 * @param scriptName  目标脚本名
 * @param kind        任务类型（新建或修复）
 * @param targetUrl   目标站点地址
 * @param requirement 用户需求描述
 * @param taskId      开发任务 id，用于隔离落盘目录
 * @author elaina
 */
public record SiteProbeRequest(String scriptName, ScriptDevKindEnum kind, String targetUrl,
                               String requirement, long taskId) {
}
