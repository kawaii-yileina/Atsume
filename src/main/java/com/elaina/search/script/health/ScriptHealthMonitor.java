package com.elaina.search.script.health;

/**
 * 脚本健康记录器：由注册中心和播放探测层调用，质量模块负责持久化与状态推导。
 *
 * 定义在 script 包内，是为了让脚本注册中心只依赖抽象，不反向依赖 quality 包。
 *
 * @author elaina
 */
public interface ScriptHealthMonitor {

    /**
     * 某一阶段成功：该阶段连续失败清零，并更新最近成功时间。
     */
    void onSuccess(String scriptName, ScriptStage stage);

    /**
     * 某一阶段失败：按异常自动分类；人机验证只记录验证时间，不计入失败。
     */
    void onFailure(String scriptName, ScriptStage stage, RuntimeException error);

    /**
     * 详情成功但播放地址不可用：由探测层明确给出分类和原因。
     */
    void onPlaybackUnavailable(String scriptName, ScriptFailureKind kind, String reason);

    /**
     * 遇到人机验证：不是源故障，不增加失败次数。
     */
    void onVerification(String scriptName);

    /**
     * 当前连续搜索失败次数，用于工坊展示和 AI 诊断。
     */
    int consecutiveSearchFailures(String scriptName);

    /**
     * 是否处于降级冷却期。冷却只由搜索失败驱动，详情和播放失败不暂停搜索。
     */
    boolean isCoolingDown(String scriptName, int threshold, long cooldownMillis);
}
