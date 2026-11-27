package com.elaina.search.config.search;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * AI 侦察抓取配置（atsume.fetch.*）
 * 用于脚本工坊的 fetchPage/fetchJson 工具：默认仅允许已激活脚本域名 + 内置白名单，
 * 开启 allow-any-domain 后 AI 可探索任意公网站点（内网段始终禁行）。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.fetch")
public class FetchProperties {

    /**
     * 全域抓取总闸：false 时仅限脚本白名单域名；true 时允许任意公网站点（SSRF 仍拦截内网）
     */
    private boolean allowAnyDomain = false;

    /**
     * 单次抓取响应体上限（字节）
     */
    private int maxBodySize = 2 * 1024 * 1024;

    /**
     * 抓取连接/读取超时（毫秒）
     */
    private long timeoutMillis = 10_000L;
}
