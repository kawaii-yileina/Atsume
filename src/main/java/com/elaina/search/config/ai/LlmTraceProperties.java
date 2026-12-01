package com.elaina.search.config.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 模型调用审计配置（atsume.ai.trace.*）。
 *
 * 关闭后不再写审计表，但模型调用本身不受影响；保留天数只影响启动时的历史清理。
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

    /**
     * 历史记录保留天数；小于等于 0 表示不自动清理。
     */
    private int retentionDays = 30;
}
