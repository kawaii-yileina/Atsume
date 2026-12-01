package com.elaina.search.script.doctor.profile;

import com.elaina.search.ai.runtime.usage.TaskTokenBudget;

/**
 * 站点探查与画像 SPI。
 *
 * 生成阶段只依赖画像，不接触原始页面；替换探查实现（例如改用浏览器渲染）
 * 不需要修改生成器。
 *
 * @author elaina
 */
public interface SiteProfiler {

    /**
     * 探查目标站点并生成画像。
     *
     * @param request 探查请求
     * @param budget  本次任务的 token 预算，探查和摘要共用
     * @return 画像与真实用量
     * @throws com.elaina.search.exception.BusinessException 探查无结论或摘要不合法
     */
    SiteProfilingResult profile(SiteProbeRequest request, TaskTokenBudget budget);
}
