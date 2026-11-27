package com.elaina.search.script;

import java.net.URI;
import java.util.Locale;

/**
 * 凭据主机匹配规则：一处定义，脚本 HTTP、图片代理和媒体代理共用。
 *
 * 一个站点保存的 Cookie 只允许发给它本身和它的子域：
 * www.pixiv.net 的 Cookie 可以发给 accounts.pixiv.net，但不能发给 evil.example，
 * 也不能发给后缀相似的 evilexample.com。跨站点共享 Cookie 只能通过显式配置的
 * 图片主机映射建立，不能由请求参数临时指定。
 *
 * @author elaina
 */
public final class CredentialHosts {

    private CredentialHosts() {
    }

    /**
     * 把外部传入的主机名归一为小写、不带方括号和端口的形式；非法值返回 null。
     *
     * 这里拒绝包含路径、用户信息、空白和控制字符的值，避免把请求参数原样拼进
     * Referer 或 Cookie 查询。
     */
    public static String normalize(String rawHost) {
        if (rawHost == null) {
            return null;
        }
        String value = rawHost.trim();
        if (value.isEmpty()) {
            return null;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c <= 0x20 || c == 0x7F) {
                return null;
            }
        }
        if (value.contains("/") || value.contains("\\") || value.contains("@")) {
            return null;
        }
        try {
            String host = URI.create("http://" + value).getHost();
            if (host == null || host.isBlank()) {
                return null;
            }
            host = host.toLowerCase(Locale.ROOT);
            if (host.startsWith("[") && host.endsWith("]")) {
                host = host.substring(1, host.length() - 1);
            }
            // 去掉 FQDN 末尾的点：example.com. 和 example.com 是同一主机。
            if (host.endsWith(".")) {
                host = host.substring(0, host.length() - 1);
            }
            return host.isBlank() ? null : host;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * requestHost 是否可以用 credentialHost 保存的凭据：
     * 完全相同，或者是 credentialHost 的子域。
     */
    public static boolean covers(String requestHost, String credentialHost) {
        String request = normalize(requestHost);
        String credential = normalize(credentialHost);
        if (request == null || credential == null) {
            return false;
        }
        return request.equals(credential) || request.endsWith("." + credential);
    }
}
