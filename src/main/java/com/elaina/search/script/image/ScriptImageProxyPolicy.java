package com.elaina.search.script.image;

import java.util.List;

import com.elaina.search.script.model.ScriptMeta;

/**
 * 脚本图片代理策略：把 imageProxy 开关与 imageProxyHosts 白名单两套配置收口到一处。
 * 开关优先，命中时按详情页主机注入凭据；未开开关时按主机白名单精细代理。
 *
 * @author elaina
 */
public final class ScriptImageProxyPolicy {

    private final ImageProxy imageProxy;

    private final ScriptMeta meta;

    public ScriptImageProxyPolicy(ImageProxy imageProxy, ScriptMeta meta) {
        this.imageProxy = imageProxy;
        this.meta = meta;
    }

    /**
     * 计算展示地址，不需要代理时返回 null。
     */
    public String displayUrlFor(String imageUrl, String refererHost) {
        if (Boolean.TRUE.equals(meta.getImageProxy())) {
            String displayUrl = imageProxy.toDisplayUrl(imageUrl, refererHost);
            return displayUrl != null && !displayUrl.equals(imageUrl) ? displayUrl : null;
        }
        List<String> proxyHosts = meta.getImageProxyHosts();
        if (proxyHosts != null && !proxyHosts.isEmpty()
                && imageProxy.supports(imageUrl, proxyHosts)) {
            return imageProxy.toDisplayUrl(imageUrl, proxyHosts);
        }
        return null;
    }
}
