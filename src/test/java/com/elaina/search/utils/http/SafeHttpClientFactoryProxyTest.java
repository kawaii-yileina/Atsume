package com.elaina.search.utils.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 代理直连列表判定。
 *
 * 国内网络下 Bangumi 等站点需要系统代理，AGE 这类站点必须直连；
 * 判定错一个方向就会让对应站点整页超时或打不开。
 */
class SafeHttpClientFactoryProxyTest {

    @Test
    @DisplayName("精确域名和子域名都按直连处理")
    void should_bypass_exact_and_subdomains() {
        List<String> patterns = List.of("agedm.io", "*.example.com", "ffzy-online2.com");
        assertTrue(SafeHttpClientFactory.hostBypassed("agedm.io", patterns));
        assertTrue(SafeHttpClientFactory.hostBypassed("www.agedm.io", patterns));
        assertTrue(SafeHttpClientFactory.hostBypassed("a.b.example.com", patterns));
        // 媒体代理直接复用这个方法；只做 equals 会让 CDN 子域名继续走代理并返回 403。
        assertTrue(SafeHttpClientFactory.hostBypassed("vip.ffzy-online2.com", patterns));
    }

    @Test
    @DisplayName("相似但不同的域名不会被误判")
    void should_not_bypass_lookalike_hosts() {
        List<String> patterns = List.of("agedm.io");
        assertFalse(SafeHttpClientFactory.hostBypassed("notagedm.io", patterns));
        assertFalse(SafeHttpClientFactory.hostBypassed("bgm.tv", patterns));
        assertFalse(SafeHttpClientFactory.hostBypassed("", patterns));
        assertFalse(SafeHttpClientFactory.hostBypassed(null, patterns));
        assertFalse(SafeHttpClientFactory.hostBypassed("agedm.io", null));
    }

    @Test
    @DisplayName("直连模式永远不会走代理")
    void direct_mode_should_never_use_proxy() throws Exception {
        ProxySelector selector = SafeHttpClientFactory.selector(
                "direct", "127.0.0.1", 7890, List.of("agedm.io"));
        assertEquals(Proxy.NO_PROXY,
                selector.select(URI.create("https://bgm.tv/")).get(0));
    }

    @Test
    @DisplayName("手动代理经本地固定 DNS 转发，直连站点仍然绕过")
    void manual_mode_should_honor_bypass_list() throws Exception {
        ProxySelector selector = SafeHttpClientFactory.selector(
                "manual", "127.0.0.1", 7890, List.of("agedm.io"));
        Proxy local = selector.select(URI.create("https://bgm.tv/")).get(0);
        assertEquals(Proxy.Type.HTTP, local.type());
        InetSocketAddress address = (InetSocketAddress) local.address();
        // 返回的是本地转发代理（临时端口），不再直接暴露上游地址；
        // 上游只会在本地代理内部按固定 IP 建立 CONNECT。
        assertTrue(address.getAddress().isLoopbackAddress());
        assertNotEquals(7890, address.getPort());
        assertEquals(Proxy.NO_PROXY,
                selector.select(URI.create("https://www.agedm.io/")).get(0));
    }
}
