package com.elaina.search.script.image;

/**
 * 图片代理 SPI（A4.1 §9.8 / §9.1）
 * <p>用于解决 i.pximg.net 等校验 Referer/Cookie 的图片源在前端 &lt;img&gt; 下裂图的问题：
 * 由服务端按"看图人自己"的凭据代理拉取。新增代理实现 = 新增实现类。</p>
 *
 * @author elaina
 */
public interface ImageProxy {

    /**
     * 该地址是否需要/支持服务端代理
     */
    boolean supports(String sourceUrl);

    /**
     * 返回给前端的展示地址：需代理时返回代理地址，否则原样返回
     */
    String toDisplayUrl(String sourceUrl);

    /**
     * 服务端拉取图片
     *
     * @param sourceUrl    原图地址
     * @param viewerUserId 看图人用户 id（可为 null，匿名不带凭据）
     */
    ImageProxyResult fetch(String sourceUrl, Long viewerUserId);

    /**
     * 空实现（未启用代理时的默认值，便于构造器注入与单测）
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
        public ImageProxyResult fetch(String sourceUrl, Long viewerUserId) {
            throw new com.elaina.search.exception.BusinessException(
                    com.elaina.search.common.ErrorCode.OPERATION_ERROR, "图片代理未启用");
        }
    };
}
