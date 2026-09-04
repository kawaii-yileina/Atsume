package com.elaina.search.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 爬虫配置（nexus.crawler.*）
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "nexus.crawler")
public class CrawlerProperties {

    /**
     * HTTP 连接/读取超时（毫秒）
     */
    private int timeoutMillis = 3000;

    /**
     * 响应体大小上限（字节），默认 5MB
     */
    private int maxBodySize = 5 * 1024 * 1024;

    /**
     * 请求 UA（爬虫合规要求）
     */
    private String userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/124.0 Safari/537.36";

    /**
     * 结果缓存 TTL（分钟）
     */
    private int cacheTtlMinutes = 5;

    /**
     * 最大重定向次数（SSRF 防护：每次跳转都要过域名白名单）
     */
    private int maxRedirects = 1;
}
