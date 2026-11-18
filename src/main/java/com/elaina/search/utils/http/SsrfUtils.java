package com.elaina.search.utils.http;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * SSRF 防护工具：判定主机解析后的地址是否全部为公网地址
 * 可复用：图片代理、AI 侦察抓取、脚本出网等任何"服务端按 URL 出网"的场景。
 * 拒绝：任意本地/环回/链路本地（含 169.254.169.254 元数据）/私网/多播/IPv6 ULA。
 *
 * @author elaina
 */
public final class SsrfUtils {

    private SsrfUtils() {
    }

    /**
     * 主机解析后的地址是否全部为公网（解析失败视为不安全）
     */
    public static boolean isPublicAddress(String host) {
        if (host == null || host.isBlank()) {
            return false;
        }
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses.length == 0) {
                return false;
            }
            for (InetAddress address : addresses) {
                if (isBlocked(address)) {
                    return false;
                }
            }
            return true;
        } catch (UnknownHostException e) {
            return false;
        }
    }

    public static boolean isPublicAddress(InetAddress[] addresses) {
        if (addresses == null || addresses.length == 0) {
            return false;
        }
        for (InetAddress address : addresses) {
            if (isBlocked(address)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isBlocked(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        if (address instanceof Inet6Address ipv6) {
            byte[] bytes = ipv6.getAddress();
            // IPv6 唯一本地地址 fc00::/7
            return (bytes[0] & 0xFE) == 0xFC;
        }
        return false;
    }
}
