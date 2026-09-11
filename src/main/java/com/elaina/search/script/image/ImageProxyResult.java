package com.elaina.search.script.image;

/**
 * 图片代理拉取结果
 *
 * @param body         图片字节
 * @param contentType  响应 Content-Type
 * @param privateCache 是否因携带用户凭据而只能私有缓存（true 时响应 Cache-Control: private）
 * @author elaina
 */
public record ImageProxyResult(byte[] body, String contentType, boolean privateCache) {
}
