package com.elaina.search.script.fetch;

import java.util.Map;

/**
 * 抓取策略 SPI（A4.1 §9.1）：主机级出网抓取
 * 内置 {@link HttpFetchStrategy}（JDK HttpClient）；可扩展浏览器渲染等实现。
 * 所有实现必须遵守出网白名单 + SSRF 防护 + 体积/超时限制。
 *
 * @author elaina
 */
public interface FetchStrategy {

    /**
     * 策略名（日志/展示）
     */
    String name();

    /**
     * 是否支持该地址
     */
    boolean supports(String url);

    /**
     * 抓取
     *
     * @param url     目标地址
     * @param headers 附加请求头（可为 null）
     */
    FetchResult fetch(String url, Map<String, String> headers);

    /**
     * 发送 POST 请求（脚本工坊观察需要 POST 的接口）。
     *
     * @param url     目标地址
     * @param body    请求体，按 UTF-8 发送
     * @param headers 附加请求头（可为 null）；未指定 Content-Type 时按表单发送
     */
    FetchResult post(String url, String body, Map<String, String> headers);
}
