package com.elaina.search.config.app;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * GitHub OAuth 配置（凭据一律走环境变量）
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "nexus.github")
public class GithubProperties {

    private String clientId;

    private String clientSecret;

    private String redirectUri;
}
