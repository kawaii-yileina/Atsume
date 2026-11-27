package com.elaina.search.config.search;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 爬虫配置（atsume.crawler.*）
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.crawler")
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
     * 最大重定向次数，配合 SSRF 白名单，每次跳转都要重新校验。
     */
    private int maxRedirects = 1;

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
         * 代理绕过列表，分号分隔，例如 agedm.io;*.agedm.io。
         * 塔读、漫客栈是国内内容站，浏览器回退也必须直连。
         */
        private String proxyBypassList = "agedm.io;*.agedm.io;tadu.com;*.tadu.com;"
                + "mkzhan.com;*.mkzhan.com;mkzcdn.com;*.mkzcdn.com";

        /**
         * 持久化 profile 目录，为空时使用用户目录下的 .atsume/browser-profiles。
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

        /**
         * 单次浏览器抓取超时时间，单位毫秒。
         */
        private long timeoutMillis = 4000;

        /**
         * 代理轮换时的最大尝试次数。
         */
        private int maxAttempts = 2;

        /**
         * 页面 JS 等挑战执行的虚拟时间预算，单位毫秒。
         */
        private long virtualTimeBudgetMillis = 3000;

        /**
         * 同时运行的浏览器进程数上限，0 表示关闭浏览器渲染，避免小内存服务器 OOM。
         */
        private int maxConcurrent = 1;

        /**
         * 启动浏览器前要求的最小可用内存，单位 MB。
         */
        private int minFreeMemoryMb = 256;

        /**
         * 获取浏览器并发槽位的等待时间，单位毫秒。
         */
        private long acquireTimeoutMillis = 1500;

        /**
         * 无头模式命令行。
         */
        private String headlessFlag = "--headless=new";

        /**
         * 浏览器语言。
         */
        private String language = "zh-CN";
    }
}
