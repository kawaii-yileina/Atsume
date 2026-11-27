package com.elaina.search.utils.http;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import okhttp3.Dns;

/**
 * 先解析并校验 IP，再把同一地址交给 OkHttp 连接。
 *
 * 校验与安全连接使用同一次解析结果，避免 DNS 重绑定造成校验后切换到内网地址。
 *
 * @author elaina
 */
public final class PinnedDns implements Dns {

    private static final int PROBE_TIMEOUT_MILLIS = 500;

    private static final long CACHE_TTL_MILLIS = 60_000L;

    private static final Cache<String, CachedAddress> CACHE = Caffeine.newBuilder()
            .maximumSize(1024)
            .expireAfterWrite(Duration.ofMinutes(5))
            .build();

    @Override
    public List<InetAddress> lookup(String hostname) throws UnknownHostException {
        InetAddress[] addresses = InetAddress.getAllByName(hostname);
        if (!SsrfUtils.isPublicAddress(addresses)) {
            throw new UnknownHostException("目标地址不是公网地址: " + hostname);
        }
        if (addresses.length == 1) {
            return List.of(addresses);
        }
        CachedAddress cached = CACHE.getIfPresent(hostname);
        if (cached != null && cached.expiresAt > System.currentTimeMillis()
                && contains(addresses, cached.address)) {
            return List.of(cached.address);
        }
        for (InetAddress address : addresses) {
            if (reachable(address, hostname)) {
                CACHE.put(hostname, new CachedAddress(address,
                        System.currentTimeMillis() + CACHE_TTL_MILLIS));
                return List.of(address);
            }
        }
        return List.of(addresses);
    }

    private boolean contains(InetAddress[] addresses, InetAddress target) {
        for (InetAddress address : addresses) {
            if (address.equals(target)) {
                return true;
            }
        }
        return false;
    }

    private boolean reachable(InetAddress address, String hostname) {
        try (Socket raw = new Socket()) {
            raw.connect(new InetSocketAddress(address, 443), PROBE_TIMEOUT_MILLIS);
            raw.setSoTimeout(PROBE_TIMEOUT_MILLIS);
            try (SSLSocket tls = (SSLSocket) SSLContext.getDefault().getSocketFactory()
                    .createSocket(raw, hostname, 443, true)) {
                tls.setSoTimeout(PROBE_TIMEOUT_MILLIS);
                tls.startHandshake();
                String request = "HEAD / HTTP/1.1\r\nHost: " + hostname
                        + "\r\nConnection: close\r\n\r\n";
                tls.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
                tls.getOutputStream().flush();
                String statusLine = new BufferedReader(new InputStreamReader(
                        tls.getInputStream(), StandardCharsets.US_ASCII)).readLine();
                return statusLine != null && statusLine.startsWith("HTTP/");
            }
        } catch (Exception e) {
            return false;
        }
    }

    private record CachedAddress(InetAddress address, long expiresAt) {
    }
}
