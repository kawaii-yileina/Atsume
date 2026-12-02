package com.elaina.search.config.search.limits;

/**
 * 网页抓取与浏览器渲染的内部固定参数。
 *
 * 这些值保证抓取行为稳定可复现，不对外开放修改；
 * 浏览器路径、代理和 profile 等部署相关项仍在 {@link CrawlerProperties}。
 *
 * @author elaina
 */
public final class CrawlerLimits {

    /**
     * HTTP 连接/读取超时（毫秒）。
     */
    public static final int TIMEOUT_MILLIS = 3_000;

    /**
     * 响应体大小上限（字节）。
     */
    public static final int MAX_BODY_SIZE = 5 * 1024 * 1024;

    /**
     * 请求 UA（爬虫合规要求）。
     */
    public static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36";

    /**
     * 最大重定向次数，配合 SSRF 白名单，每次跳转都要重新校验。
     */
    public static final int MAX_REDIRECTS = 1;

    /**
     * 浏览器代理绕过列表：这些站点走代理会失败，必须直连。
     */
    public static final String BROWSER_PROXY_BYPASS_LIST =
            "agedm.io;*.agedm.io;tadu.com;*.tadu.com;mkzhan.com;*.mkzhan.com;mkzcdn.com;*.mkzcdn.com";

    /**
     * 单次浏览器抓取超时（毫秒）。
     */
    public static final long BROWSER_TIMEOUT_MILLIS = 4_000L;

    /**
     * 代理轮换时的最大尝试次数。
     */
    public static final int BROWSER_MAX_ATTEMPTS = 2;

    /**
     * 同时运行的浏览器进程数上限。
     */
    public static final int BROWSER_MAX_CONCURRENT = 1;

    /**
     * 启动浏览器前要求的最小可用内存（MB）。
     */
    public static final int BROWSER_MIN_FREE_MEMORY_MB = 256;

    /**
     * 获取浏览器并发槽位的等待时间（毫秒）。
     */
    public static final long BROWSER_ACQUIRE_TIMEOUT_MILLIS = 1_500L;

    /**
     * 无头模式命令行。
     */
    public static final String BROWSER_HEADLESS_FLAG = "--headless=new";

    /**
     * 浏览器语言。
     */
    public static final String BROWSER_LANGUAGE = "zh-CN";

    private CrawlerLimits() {
    }
}
