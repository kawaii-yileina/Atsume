package com.elaina.search.config.search;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 网页 AI 重排配置。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.search.rerank")
public class RerankProperties {

    private boolean enabled = true;

    private int enginePageLimit = 20;

    private int maxCandidates = 30;

    private int topN = 10;

    private int contentMaxChars = 1500;

    private int contentMaxBytes = 512 * 1024;

    private long contentTimeoutMillis = 5000;
}
