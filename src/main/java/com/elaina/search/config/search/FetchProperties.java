package com.elaina.search.config.search;

import org.springframework.boot.context.properties.ConfigurationProperties;

import com.elaina.search.config.search.limits.FetchLimits;

import lombok.Data;

/**
 * AI 侦察抓取配置（atsume.fetch.*）。
 *
 * 默认仅允许已激活脚本域名 + 内置白名单，开启 allow-any-domain 后
 * AI 可探索任意公网站点（内网段始终禁行）。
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
}
