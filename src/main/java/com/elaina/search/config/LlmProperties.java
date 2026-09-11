package com.elaina.search.config;

import java.util.HashMap;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 脚本工坊 LLM 配置（nexus.llm.*）：按角色配置提供商/模型（配置文件默认值）
 * <p>示例：</p>
 * <pre>
 * nexus:
 *   llm:
 *     roles:
 *       doctor:   { base-url: https://api.a.com/v1, api-key: xxx, model: strong-model }
 *       reviewer: { base-url: https://api.b.com/v1, api-key: yyy, model: other-model }
 *       quality:  { model: main-model }   # 只覆盖模型名，其余回退 nexus.ai
 * </pre>
 * <p>未配置的角色回退 {@link AiProperties}（nexus.ai.*）。管理员可在运行时通过数据库覆盖。</p>
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "nexus.llm")
public class LlmProperties {

    /**
     * 角色名（doctor/reviewer/quality）→ 角色配置
     */
    private Map<String, LlmRoleConfig> roles = new HashMap<>();
}
