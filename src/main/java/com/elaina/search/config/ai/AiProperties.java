package com.elaina.search.config.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * AI 默认提供商配置（atsume.ai.*）。
 *
 * 这里的值只是文件默认值，运行时会被角色配置表中的记录覆盖；
 * api-key 一律由环境变量注入，不写进源码和数据文件。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.ai")
public class AiProperties {

    /**
     * AI 总开关（关闭时 /agent 提示不可用，/search 不受影响）。
     */
    private boolean enabled = false;

    /**
     * OpenAI 兼容协议地址（如 https://open.bigmodel.cn/api/paas/v4）。
     */
    private String baseUrl = "";

    /**
     * API Key（环境变量注入，禁止明文提交）。
     */
    private String apiKey = "";

    /**
     * 模型名（默认智谱免费档 GLM-4-Flash，零成本跑通）。
     */
    private String model = "glm-4-flash";
}
