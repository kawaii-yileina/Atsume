package com.elaina.search.config.search;

import org.springframework.boot.context.properties.ConfigurationProperties;

import com.elaina.search.config.search.limits.RerankLimits;

import lombok.Data;

/**
 * 网页 AI 重排开关（atsume.search.rerank.*）。
 *
 * 候选规模、正文截断和超时见 {@link RerankLimits}。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.search.rerank")
public class RerankProperties {

    /**
     * 是否启用网页 AI 重排。
     */
    private boolean enabled = true;
}
