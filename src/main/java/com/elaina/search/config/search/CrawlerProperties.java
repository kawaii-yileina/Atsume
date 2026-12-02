package com.elaina.search.config.search;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

import com.elaina.search.config.search.limits.CrawlerLimits;

import lombok.Data;

/**
 * 爬虫部署配置（atsume.crawler.*）。
 *
 * 浏览器可执行文件、代理和 profile 需要按机器环境调整；
 * 超时、UA、并发等固定抓取参数见 {@link CrawlerLimits}。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.crawler")
public class CrawlerProperties {

    /**
     * 浏览器渲染配置，用于动态页面和人工验证。
     */
    private Browser browser = new Browser();

    @Data
    public static class Browser {

        /**
         * 是否启用浏览器渲染；未找到 Chrome 时自动回退 HTTP。
         */
        private boolean enabled = true;

        /**
         * Chrome 或 Edge 可执行文件路径，为空时自动探测。
         */
        private String chromePath = "";

        /**
         * 现有浏览器的 CDP 地址，例如 http://host.docker.internal:9222。
         * 配置后直接复用宿主机 Edge/Chrome，不启动容器内 Chrome。
         */
        private String remoteDebuggingUrl = "";

        /**
         * 浏览器代理地址，例如 http://127.0.0.1:7890。
         */
        private String proxyServer = "";

        /**
         * 代理池，配置后按轮询选择；为空时使用 proxyServer。
         */
        private List<String> proxies = new ArrayList<>();

        /**
         * 持久化 profile 目录，为空时使用数据目录下的 browser-profiles。
         */
        private String profileDir = "";

        /**
         * 是否复用 profile 保存 Cookie 和本地存储。
         */
        private boolean persistentProfile = true;

        /**
         * 是否自动探测本机 Chrome 或 Edge。
         */
        private boolean autoDetect = true;
    }
}
