package com.elaina.search.utils.http.proxy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代理选择器：有上游代理时换成本地固定 DNS 转发，直连时保持直连。
 *
 * @author elaina
 */
class PinnedLocalProxySelectorTest {

    @Test
    @DisplayName("上游代理被替换为本地转发地址")
    void should_wrap_upstream_proxy_with_local_address() {
        Proxy upstream = new Proxy(Proxy.Type.HTTP,
                new InetSocketAddress("127.0.0.1", 7890));

        List<Proxy> selected = new PinnedLocalProxySelector(fixedSelector(upstream))
                .select(URI.create("https://bgm.tv/"));

        assertEquals(1, selected.size());
        assertEquals(Proxy.Type.HTTP, selected.get(0).type());
        InetSocketAddress address = (InetSocketAddress) selected.get(0).address();
        assertTrue(address.getAddress().isLoopbackAddress());
        assertNotEquals(7890, address.getPort());
        // 本地代理必须使用已解析的回环地址，避免 OkHttp 再走一次 PinnedDns 时拒绝回环。
        assertTrue(address.getAddress() != null);
    }

    @Test
    @DisplayName("上游返回直连时不会启动本地代理")
    void should_keep_direct_when_upstream_is_direct() {
        assertEquals(Proxy.NO_PROXY,
                new PinnedLocalProxySelector(fixedSelector(Proxy.NO_PROXY))
                        .select(URI.create("https://bgm.tv/")).get(0));
    }

    @Test
    @DisplayName("上游选择器异常时回退直连，不阻断请求")
    void should_fallback_to_direct_on_selection_error() {
        ProxySelector broken = new ProxySelector() {
            @Override
            public List<Proxy> select(URI uri) {
                throw new IllegalStateException("boom");
            }

            @Override
            public void connectFailed(URI uri, SocketAddress sa, IOException ioe) {
                // 测试替身不需要处理连接失败。
            }
        };
        assertEquals(Proxy.NO_PROXY,
                new PinnedLocalProxySelector(broken).select(URI.create("https://bgm.tv/")).get(0));
    }

    private ProxySelector fixedSelector(Proxy proxy) {
        return new ProxySelector() {
            @Override
            public List<Proxy> select(URI uri) {
                return List.of(proxy);
            }

            @Override
            public void connectFailed(URI uri, SocketAddress sa, IOException ioe) {
                // 测试替身不需要处理连接失败。
            }
        };
    }
}
