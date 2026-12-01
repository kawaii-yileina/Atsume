package com.elaina.search.ai.runtime.context;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 工具结果上下文策略配置（atsume.ai.tool-result.*）。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.ai.tool-result")
public class ToolResultProperties {

    /**
     * 单条工具结果进入上下文的最大字符数；超过后保留头尾并落盘。
     */
    private int maxChars = 10_000;

    /**
     * 截断后保留的头部字符数。
     */
    private int headChars = 4_000;

    /**
     * 截断后保留的尾部字符数。
     */
    private int tailChars = 1_000;

    /**
     * 是否把完整结果落盘；关闭后只保留头尾摘要。
     */
    private boolean spillEnabled = true;
}
