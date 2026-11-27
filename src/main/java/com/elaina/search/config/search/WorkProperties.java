package com.elaina.search.config.search;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 作品详情缓存配置。
 *
 * 作品详情和聚合来源变动不频繁，默认保留一天；播放源失效时由探测逻辑主动清除。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.search.work")
public class WorkProperties {

    private long detailCacheTtlSeconds = 86_400;

    private long groupCacheTtlSeconds = 86_400;

    /**
     * 详情页播放源查询缓存，保持短 TTL，避免频繁请求源站。
     */
    private long sourceCacheTtlSeconds = 120;
}

