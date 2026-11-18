package com.elaina.search.ai.proxy;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * Python AI 服务连接配置。
 */
@Data
@ConfigurationProperties(prefix = "nexus.ai-py")
public class AiPyProperties {

    private String baseUrl = "http://127.0.0.1:8107";

    private String internalToken = "";

    private long timeoutSeconds = 30;
}
