package com.elaina.search.config.script;

import java.util.List;

/**
 * 脚本工坊生成与探查阶段的固定预算。
 *
 * 生产环境使用 {@link #DEFAULT}；测试需要加快轮次或减少抓取次数时构造独立实例。
 *
 * @param maxRounds 生成流水线最大轮次
 * @param tokenLimitPerTask 单任务 token 上限
 * @param maxScriptLength 脚本最大长度
 * @param qualityMinScore 质量校验最低分
 * @param testKeywords 沙箱实测关键词兜底池
 * @param skillTextLimit 技能文档长度上限
 * @param probeMaxToolRounds 探查阶段工具轮次上限
 * @param exploreMaxCalls 探查阶段抓取次数上限
 * @param siteProfileMaxChars 站点画像正文字符上限
 * @param siteProfileInputChars 摘要输入字符上限
 * @param contextMaxTokens 探查上下文 token 上限
 * @param contextMaxTurns 探查上下文轮数上限
 * @param retainRecentToolResults 压缩时保留的最近工具结果数
 * @param diffEditEnabled 修复轮是否使用内联编辑
 * @author elaina
 */
public record ScriptDevLimits(
        int maxRounds,
        long tokenLimitPerTask,
        int maxScriptLength,
        int qualityMinScore,
        List<String> testKeywords,
        int skillTextLimit,
        int probeMaxToolRounds,
        int exploreMaxCalls,
        int siteProfileMaxChars,
        int siteProfileInputChars,
        int contextMaxTokens,
        int contextMaxTurns,
        int retainRecentToolResults,
        boolean diffEditEnabled) {

    public static final ScriptDevLimits DEFAULT = new ScriptDevLimits(
            ScriptLimits.DEV_MAX_ROUNDS,
            ScriptLimits.DEV_TOKEN_LIMIT_PER_TASK,
            ScriptLimits.DEV_MAX_SCRIPT_LENGTH,
            ScriptLimits.DEV_QUALITY_MIN_SCORE,
            ScriptLimits.DEV_TEST_KEYWORDS,
            ScriptLimits.DEV_SKILL_TEXT_LIMIT,
            ScriptLimits.DEV_PROBE_MAX_TOOL_ROUNDS,
            ScriptLimits.DEV_EXPLORE_MAX_CALLS,
            ScriptLimits.DEV_SITE_PROFILE_MAX_CHARS,
            ScriptLimits.DEV_SITE_PROFILE_INPUT_CHARS,
            ScriptLimits.DEV_CONTEXT_MAX_TOKENS,
            ScriptLimits.DEV_CONTEXT_MAX_TURNS,
            ScriptLimits.DEV_RETAIN_RECENT_TOOL_RESULTS,
            ScriptLimits.DEV_DIFF_EDIT_ENABLED);

    public ScriptDevLimits {
        testKeywords = List.copyOf(testKeywords);
    }

    public ScriptDevLimits withMaxRounds(int value) {
        return new ScriptDevLimits(value, tokenLimitPerTask, maxScriptLength, qualityMinScore,
                testKeywords, skillTextLimit, probeMaxToolRounds, exploreMaxCalls,
                siteProfileMaxChars, siteProfileInputChars, contextMaxTokens, contextMaxTurns,
                retainRecentToolResults, diffEditEnabled);
    }

    public ScriptDevLimits withDiffEditEnabled(boolean value) {
        return new ScriptDevLimits(maxRounds, tokenLimitPerTask, maxScriptLength, qualityMinScore,
                testKeywords, skillTextLimit, probeMaxToolRounds, exploreMaxCalls,
                siteProfileMaxChars, siteProfileInputChars, contextMaxTokens, contextMaxTurns,
                retainRecentToolResults, value);
    }

    public ScriptDevLimits withExploreMaxCalls(int value) {
        return new ScriptDevLimits(maxRounds, tokenLimitPerTask, maxScriptLength, qualityMinScore,
                testKeywords, skillTextLimit, probeMaxToolRounds, value,
                siteProfileMaxChars, siteProfileInputChars, contextMaxTokens, contextMaxTurns,
                retainRecentToolResults, diffEditEnabled);
    }
}
