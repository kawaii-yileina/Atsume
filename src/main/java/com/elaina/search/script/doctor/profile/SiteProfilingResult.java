package com.elaina.search.script.doctor.profile;

import com.elaina.search.ai.runtime.usage.ModelUsage;

/**
 * 站点探查结果。
 *
 * 除画像外还带回探查和摘要的真实用量，生成器把它们并入同一次生成的用量，
 * 保证一个任务的事件里能看到完整成本。
 *
 * @param profile    结构化站点画像
 * @param usage      探查与摘要累计用量
 * @param modelCalls 探查与摘要的模型调用次数
 * @author elaina
 */
public record SiteProfilingResult(SiteProfile profile, ModelUsage usage, int modelCalls) {
}
