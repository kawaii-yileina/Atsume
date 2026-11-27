package com.elaina.search.script.image;

import com.elaina.search.script.CredentialHosts;

/**
 * 图片代理的凭据决策。
 *
 * 为什么单独抽出来：图片地址和凭据站点经常不是同一个主机（i.pximg.net 的图需要
 * www.pixiv.net 的 Cookie），但请求参数里的 referer 是外部可控的，不能直接拿它
 * 当凭据主机。这里把“用哪个站点的凭据”收敛成三条固定规则：
 * 1. 配置里显式映射的图片主机，信任映射目标（例如 i.pximg.net → www.pixiv.net）；
 * 2. 没有映射时，只有 referer 是图片主机本身或它的父域才采用；
 * 3. 其它情况一律用图片主机自己的凭据。
 * 只有 https 目标才允许附带 Cookie，避免 Cookie 明文出网。
 *
 * @author elaina
 */
public final class ImageCredentialResolver {

    private ImageCredentialResolver() {
    }

    /**
     * @param imageHost            实际要拉取的图片主机
     * @param requestedReferer    请求参数 referer，可为空，外部可控
     * @param mappedCredentialHost 配置里的图片主机到凭据主机映射，可为空
     * @param secureTarget         图片地址是否为 https
     */
    public static Plan resolve(String imageHost, String requestedReferer,
                               String mappedCredentialHost, boolean secureTarget) {
        String image = CredentialHosts.normalize(imageHost);
        if (image == null) {
            return null;
        }
        String mapped = CredentialHosts.normalize(mappedCredentialHost);
        String requested = CredentialHosts.normalize(requestedReferer);

        String credentialHost;
        if (mapped != null) {
            // 显式映射属于受控配置，允许跨域（i.pximg.net 与 www.pixiv.net）。
            credentialHost = mapped;
        } else if (requested != null && CredentialHosts.covers(image, requested)) {
            credentialHost = requested;
        } else {
            credentialHost = image;
        }
        String refererHost = requested != null ? requested : credentialHost;
        return new Plan(credentialHost, refererHost, secureTarget);
    }

    /**
     * @param credentialHost 应该读取哪一站点的凭据
     * @param refererHost    实际发送的 Referer 主机
     * @param attachCredential 是否允许把 Cookie 发出去
     */
    public record Plan(String credentialHost, String refererHost, boolean attachCredential) {
    }
}
