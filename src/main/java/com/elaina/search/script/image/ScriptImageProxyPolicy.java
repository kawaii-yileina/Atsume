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
        // imageProxy 是后来加的总开关，表示脚本要求代理它返回的全部图片，优先级高于主机白名单；
        // 两者同时配置时按开关走，避免行为取决于字段书写顺序。
        if (Boolean.TRUE.equals(meta.getImageProxy())) {
            String displayUrl = imageProxy.toDisplayUrl(imageUrl, refererHost);
            // 代理实现原样返回原地址时视为“无需代理”，对外给 null，让前端直接用原图。
            return displayUrl != null && !displayUrl.equals(imageUrl) ? displayUrl : null;
        }
        // imageProxyHosts 是旧版按图片域名声明的细粒度配置，保留它是因为大量存量脚本只写了这个；
        // 新脚本可以只写 imageProxy 开关，旧脚本不改也能继续工作。
        List<String> proxyHosts = meta.getImageProxyHosts();
        if (proxyHosts != null && !proxyHosts.isEmpty()
                && imageProxy.supports(imageUrl, proxyHosts)) {
            return imageProxy.toDisplayUrl(imageUrl, proxyHosts);
        }
        return null;
    }
}
