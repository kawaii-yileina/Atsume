package com.elaina.search.utils.http.proxy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.util.List;

import lombok.extern.slf4j.Slf4j;

/**
 * 把上游代理换成“本地固定 DNS 转发代理”。
 *
 * 上游选择器仍然决定某个地址要不要走代理、走哪个代理；这里只是在真正返回之前插一层
 * 本地转发，避免上游代理自己解析域名。没有上游代理或命中直连列表时原样返回，
 * 直连路径继续由 {@code PinnedDns} 固定解析。
 *
 * @author elaina
 */
@Slf4j
public final class PinnedLocalProxySelector extends ProxySelector {

    private final ProxySelector upstreamSelector;

    public PinnedLocalProxySelector(ProxySelector upstreamSelector) {
        this.upstreamSelector = upstreamSelector;
    }

    @Override
    public List<Proxy> select(URI uri) {
        if (upstreamSelector == null) {
            return List.of(Proxy.NO_PROXY);
        }
        List<Proxy> upstream;
        try {
            upstream = upstreamSelector.select(uri);
        } catch (RuntimeException e) {
            log.debug("upstream proxy select failed, reason={}", e.getMessage());
            return List.of(Proxy.NO_PROXY);
        }
        if (upstream == null || upstream.isEmpty()) {
            return List.of(Proxy.NO_PROXY);
        }
        for (Proxy proxy : upstream) {
            if (proxy.type() == Proxy.Type.DIRECT) {
                continue;
            }
            PinnedForwardProxy local = PinnedForwardProxy.forUpstream(proxy);
            if (local == null) {
                // 本地转发起不来时退回上游代理，宁可少一层保护也不能让整个网络不可用。
                return List.of(proxy);
            }
            InetSocketAddress address = local.address();
            if (address.getAddress() == null) {
                return List.of(proxy);
            }
            return List.of(new Proxy(Proxy.Type.HTTP, address));
        }
        return List.of(Proxy.NO_PROXY);
    }

    @Override
    public void connectFailed(URI uri, SocketAddress address, IOException failure) {
        if (upstreamSelector != null) {
            upstreamSelector.connectFailed(uri, address, failure);
        }
    }
}
