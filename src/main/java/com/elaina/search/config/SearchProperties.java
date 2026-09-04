package com.elaina.search.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 搜索配置（nexus.search.*）
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "nexus.search")
public class SearchProperties {

    /**
     * 聚合搜索整体超时（毫秒）：单源超时即降级为空结果，不拖垮整次聚合
     */
    private long aggregateTimeoutMillis = 3000;

    /**
     * 聚合时每个网页引擎取的条数
     */
    private int webResultSize = 10;

    /**
     * 聚合时图片源取的条数
     */
    private int picturePageSize = 10;
}
