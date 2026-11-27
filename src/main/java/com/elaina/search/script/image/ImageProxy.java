package com.elaina.search.script.image;

import java.util.List;

/**
 * 图片代理 SPI（A4.1 §9.8 / §9.1）。
 *
 * 用于解决 i.pximg.net 等校验 Referer/Cookie 的图片源在前端 <img> 下裂图的问题：
 * 由服务端按本机保存的凭据代理拉取。新增代理实现 = 新增实现类。
 *
 * @author elaina
 */
public interface ImageProxy {

    /**
     * 该地址是否需要/支持服务端代理。
     */
    boolean supports(String sourceUrl);

    /**
     * 返回给前端的展示地址：需代理时返回代理地址，否则原样返回。
     */
    String toDisplayUrl(String sourceUrl);

    /**
     * 服务端拉取图片。
     *
     * @param sourceUrl 原图地址
     */
    ImageProxyResult fetch(String sourceUrl);

    /**
     * 按脚本声明的图片代理主机判断是否需要代理。
     */
    default boolean supports(String sourceUrl, List<String> imageProxyHosts) {
        return supports(sourceUrl);
    }

    /**
     * 按脚本声明的图片代理主机生成展示地址。
     */
    default String toDisplayUrl(String sourceUrl, List<String> imageProxyHosts) {
        return toDisplayUrl(sourceUrl);
    }

    /**
     * 指定 Referer/Cookie 注入主机的展示地址（脚本级 imageProxy 开关用）。
     */
    default String toDisplayUrl(String sourceUrl, String credentialHost) {
        return toDisplayUrl(sourceUrl);
    }

    /**
     * 带 Referer/Cookie 站点主机的代理拉取。
     */
    default ImageProxyResult fetch(String sourceUrl, String credentialHost) {
        return fetch(sourceUrl);
    }

    /**
     * 带来源脚本的代理拉取：来源可识别时只允许该脚本声明的主机。
     */
    ImageProxyResult fetch(String sourceUrl, String credentialHost, String sourceName);

    /**
     * 同时带 Referer 主机和来源脚本的展示地址。
     */
    String toDisplayUrl(String sourceUrl, String credentialHost, String sourceName);

    /**
     * 按脚本声明的图片代理主机生成带来源的展示地址。
     * 单独命名是为了和 (url, credentialHost, sourceName) 区分，避免 null 实参产生重载歧义。
     */
    String toDisplayUrlForHosts(String sourceUrl, List<String> imageProxyHosts, String sourceName);

    /**
     * 空实现（未启用代理时的默认值，便于构造器注入与单测）。
     */
    ImageProxy IDENTITY = new ImageProxy() {
        @Override
        public boolean supports(String sourceUrl) {
            return false;
        }

        @Override
        public String toDisplayUrl(String sourceUrl) {
            return sourceUrl;
        }

        @Override
        public ImageProxyResult fetch(String sourceUrl) {
            throw new com.elaina.search.exception.BusinessException(
                    com.elaina.search.common.ErrorCode.OPERATION_ERROR, "图片代理未启用");
        }

        @Override
        public ImageProxyResult fetch(String sourceUrl, String credentialHost, String sourceName) {
            return fetch(sourceUrl);
        }

        @Override
        public String toDisplayUrl(String sourceUrl, String credentialHost, String sourceName) {
            return sourceUrl;
        }

        @Override
        public String toDisplayUrlForHosts(String sourceUrl, List<String> imageProxyHosts,
                                           String sourceName) {
            return sourceUrl;
        }
    };
}
