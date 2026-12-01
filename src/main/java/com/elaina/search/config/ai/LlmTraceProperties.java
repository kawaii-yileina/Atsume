package com.elaina.search.config.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 模型调用审计开关（atsume.ai.trace.*）。
 *
 * 关闭后不再写审计表，但模型调用本身不受影响；
 * 历史保留天数见 {@link LlmTraceLimits}。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.ai.trace")
public class LlmTraceProperties {

    /**
     * 是否记录模型调用；默认开启，排查和成本分析都依赖这份数据。
     */
    private boolean enabled = true;
}
