package com.elaina.search.config.ai;

import java.util.HashMap;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 脚本工坊 LLM 配置（atsume.llm.*）：按角色配置提供商/模型（配置文件默认值）
 * 示例：
 *
 * atsume:
 *   llm:
 *     roles:
 *       doctor:   { base-url: https://api.a.com/v1, api-key: xxx, model: strong-model }
 *       reviewer: { base-url: https://api.b.com/v1, api-key: yyy, model: other-model }
 *       quality:  { model: main-model }   # 只覆盖模型名，其余回退 atsume.ai
 *
 * 未配置的角色回退 {@link AiProperties}（atsume.ai.*）。运行时可通过数据库覆盖。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.llm")
public class LlmProperties {

    /**
     * 角色名（doctor/reviewer/quality）→ 角色配置
     */
    private Map<String, LlmRoleConfig> roles = new HashMap<>();

    /**
     * 推理模型兼容：解析 reasoning_content 到 thinking（对非推理模型无副作用）
     */
    private boolean returnThinking = true;

    /**
     * 推理模型兼容：多轮对话回传 reasoning_content（DeepSeek 等推理模型要求）
     */
    private boolean sendThinking = true;
}
