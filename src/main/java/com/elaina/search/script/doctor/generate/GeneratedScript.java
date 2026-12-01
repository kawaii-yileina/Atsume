package com.elaina.search.script.doctor.generate;

import com.elaina.search.ai.runtime.usage.ModelUsage;
import com.elaina.search.script.doctor.profile.SiteProfile;

/**
 * 脚本生成结果
 *
 * @param content     脚本原文
 * @param model       使用的模型
 * @param durationMs  耗时（毫秒）
 * @param usage       本次生成累计的真实 token 用量（含探查与摘要）
 * @param siteProfile 本次使用的站点画像，供后续修复轮次复用
 * @author elaina
 */
public record GeneratedScript(String content, String model, long durationMs, ModelUsage usage,
                              SiteProfile siteProfile) {

    /**
     * 兼容不关心用量和画像的调用方与测试。
     */
    public GeneratedScript(String content, String model, long durationMs) {
        this(content, model, durationMs, ModelUsage.EMPTY, null);
    }
}
