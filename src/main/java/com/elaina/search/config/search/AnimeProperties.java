package com.elaina.search.config.search;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 番剧元数据与弹幕配置。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "nexus.search.anime")
public class AnimeProperties {

    /**
     * 是否请求 Bangumi 元数据。
     */
    private boolean metadataEnabled = true;

    /**
     * 是否启用 DandanPlay 弹幕。未配置 AppId/AppKey 时自动降级为空弹幕。
     */
    private boolean danmakuEnabled = true;

    private String dandanAppId = "";

    private String dandanAppKey = "";

    private long metadataTimeoutMillis = 6000;

    private long danmakuTimeoutMillis = 6000;

    private int commentLimit = 20;

    private long cacheTtlSeconds = 86_400;

    private long danmakuCacheTtlSeconds = 600;
}

