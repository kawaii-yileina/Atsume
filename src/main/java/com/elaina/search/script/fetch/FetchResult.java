package com.elaina.search.script.fetch;

/**
 * 抓取结果（A4.1 侦察工具用）
 *
 * @param status       HTTP 状态码
 * @param contentType  响应 Content-Type
 * @param body         响应体（已按上限截断）
 * @param finalUrl     实际请求地址
 * @author elaina
 */
public record FetchResult(int status, String contentType, String body, String finalUrl) {
}
