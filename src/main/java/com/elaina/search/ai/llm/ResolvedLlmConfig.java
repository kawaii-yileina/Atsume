package com.elaina.search.ai.llm;

import org.apache.commons.lang3.StringUtils;

/**
 * 解析后的 LLM 角色配置（合并 DB 覆盖 / 配置文件 / atsume.ai 回退）
 *
 * @param role           角色
 * @param baseUrl        OpenAI 兼容 base-url（提供商）
 * @param apiKey         API Key（已解密）
 * @param model          模型名
 * @param temperature    温度
 * @param maxTokens      最大输出 token
 * @param timeoutSeconds 超时（秒）
 * @param enabled        是否启用
 * @param source         来源：DB / CONFIG / AI
 * @author elaina
 */
public record ResolvedLlmConfig(LlmRole role, String baseUrl, String apiKey, String model,
                                double temperature, int maxTokens, long timeoutSeconds,
                                boolean enabled, String source) {

    /**
     * 是否可用于构建模型（base-url / api-key / model 均齐备且启用）
     */
    public boolean usable() {
        return enabled
                && StringUtils.isNotBlank(baseUrl)
                && StringUtils.isNotBlank(apiKey)
                && StringUtils.isNotBlank(model);
    }
}
