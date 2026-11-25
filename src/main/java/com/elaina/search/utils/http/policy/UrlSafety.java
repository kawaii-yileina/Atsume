package com.elaina.search.utils.http.policy;

import java.net.URI;
import java.util.Locale;

import com.elaina.search.utils.http.SsrfUtils;

/**
 * URL 安全校验的唯一入口。
 *
 * 以前每个需要出网的地方都自己写一遍“解析、协议、主机、白名单、内网地址”，
 * 一共九份；改一条规则要翻九个文件，漏掉一个就是安全缺口。
 * 现在所有规则都收敛到这里，调用方只提供 {@link UrlPolicy}。
 *
 * 校验顺序：解析 → 协议 → 主机 → 白名单 → 公网地址。
 * 白名单放在公网地址前面，未知主机不用先做一次 DNS 解析。
 *
 * @author elaina
 */
public final class UrlSafety {

    private UrlSafety() {
    }

    /**
     * 校验字符串地址，返回可直接用于请求的 URI
     *
     * @throws UrlRejectedException 未通过校验
     */
    public static URI require(String rawUrl, UrlPolicy policy) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw reject(policy, UrlRejectedException.Reason.EMPTY, null);
        }
        URI uri;
        try {
            uri = URI.create(rawUrl.trim());
        } catch (IllegalArgumentException e) {
            throw reject(policy, UrlRejectedException.Reason.MALFORMED, null);
        }
        return require(uri, policy);
    }

    /**
     * 校验已经解析过的地址，重定向每一跳复用它
     *
     * @throws UrlRejectedException 未通过校验
     */
    public static URI require(URI uri, UrlPolicy policy) {
        if (uri == null) {
            throw reject(policy, UrlRejectedException.Reason.EMPTY, null);
        }
        if (policy.upgradeHttpToHttps() && "http".equalsIgnoreCase(uri.getScheme())) {
            uri = upgradeToHttps(uri, policy);
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!policy.schemes().contains(scheme)) {
            throw reject(policy, UrlRejectedException.Reason.SCHEME, uri.getHost());
        }
        String host = UrlPolicy.normalizeHost(uri.getHost());
        if (host.isBlank()) {
            throw reject(policy, UrlRejectedException.Reason.MISSING_HOST, null);
        }
        if (!policy.hostRule().test(host)) {
            throw reject(policy, UrlRejectedException.Reason.HOST_NOT_ALLOWED, host);
        }
        if (policy.requirePublicAddress() && !SsrfUtils.isPublicAddress(host)) {
            throw reject(policy, UrlRejectedException.Reason.PRIVATE_ADDRESS, host);
        }
        return uri;
    }

    /**
     * 只替换协议，保留端口、路径、查询和片段，避免误改查询参数里的 http:// 文本
     */
    private static URI upgradeToHttps(URI uri, UrlPolicy policy) {
        try {
            return new URI("https", uri.getUserInfo(), uri.getHost(), uri.getPort(),
                    uri.getPath(), uri.getQuery(), uri.getFragment());
        } catch (Exception e) {
            throw reject(policy, UrlRejectedException.Reason.MALFORMED, uri.getHost());
        }
    }

    private static UrlRejectedException reject(UrlPolicy policy, UrlRejectedException.Reason reason,
                                               String host) {
        return new UrlRejectedException(policy.messages().render(reason, host), reason, host);
    }
}
