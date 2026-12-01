package com.elaina.search.utils.http;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.*;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

import com.elaina.search.utils.http.proxy.PinnedLocalProxySelector;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;

/**
 * 统一构造 HTTP 客户端。
 *
 * 固定并校验 DNS、统一超时、按域名决定是否走代理，并合并 Windows 根证书，
 * 兼容系统代理与需要绕过代理的站点。
 *
 * @author elaina
 */
@Slf4j
public final class SafeHttpClientFactory {

    /**
     * 统一的浏览器 UA。脚本探测、视频代理等要模拟真实浏览器访问的入口都复用它，
     * 避免探测被站点按非浏览器 UA 拒绝、播放却能用。
     */
    public static final String BROWSER_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36";

    private static final Object SSL_LOCK = new Object();

    private static volatile SSLSocketFactory sslSocketFactory;

    private static volatile X509TrustManager trustManager;

    private static volatile SSLContext sslContext;

    private SafeHttpClientFactory() {
    }

    public static OkHttpClient create(long timeoutMillis, String proxyHost, int proxyPort) {
        return create(timeoutMillis, proxyHost, proxyPort, List.of());
    }

    public static OkHttpClient create(long timeoutMillis, String proxyHost, int proxyPort,
                                      Collection<String> proxyBypassHosts) {
        return create(timeoutMillis, "system", proxyHost, proxyPort, proxyBypassHosts);
    }

    /**
     * 按代理模式构造客户端。
     *
     * `direct` 强制直连，`manual` 使用指定 HTTP 代理，其余情况跟随系统代理。
     * 直连列表对所有模式都生效，保证 agedm.io 这类“只能直连”的站点不被代理节点挡住。
     */
    public static OkHttpClient create(long timeoutMillis, String proxyMode,
                                      String proxyHost, int proxyPort,
                                      Collection<String> proxyBypassHosts) {
        long timeout = Math.max(50L, timeoutMillis);
        OkHttpClient.Builder builder = baseBuilder(proxyMode, proxyHost, proxyPort, proxyBypassHosts);
        return builder.connectTimeout(Duration.ofMillis(timeout)).protocols(List.of(Protocol.HTTP_1_1,Protocol.HTTP_2))
                .readTimeout(Duration.ofMillis(timeout))
                .writeTimeout(Duration.ofMillis(timeout))
                .callTimeout(Duration.ofMillis(timeout))
                .build();
    }

    /**
     * 流式读取允许的最长空闲时间：超过说明上游已经卡死。
     *
     * 不能设为 0：上游接受 TCP/TLS 连接后不返回响应头时，请求线程会永久阻塞，
     * 播放器重试几次就会耗尽 Tomcat 工作线程，连搜索和收藏都一起卡住。
     * 30 秒足够覆盖正常的分片间隔和用户暂停。
     */
    private static final Duration STREAMING_IDLE_TIMEOUT = Duration.ofSeconds(30);

    /**
     * 构造长连接客户端：视频代理要按用户拖动进度条持续读几十秒，
     * 不能设置整体超时，否则播放到一半会被客户端主动断开。
     * 但读空闲必须有上限，避免上游半死连接长期占住线程。
     */
    public static OkHttpClient createStreaming(long connectTimeoutMillis, String proxyMode,
                                               String proxyHost, int proxyPort,
                                               Collection<String> proxyBypassHosts) {
        long connectTimeout = Math.max(1000L, connectTimeoutMillis);
        OkHttpClient.Builder builder = baseBuilder(proxyMode, proxyHost, proxyPort, proxyBypassHosts);
        return builder.connectTimeout(Duration.ofMillis(connectTimeout))
                .readTimeout(STREAMING_IDLE_TIMEOUT)
                .writeTimeout(Duration.ZERO)
                .callTimeout(Duration.ZERO)
                .build();
    }

    /**
     * 所有出网客户端共用的基础配置：固定 DNS、禁止自动跟随跳转、统一代理选择。
     */
    private static OkHttpClient.Builder baseBuilder(String proxyMode, String proxyHost,
                                                    int proxyPort,
                                                    Collection<String> proxyBypassHosts) {
        OkHttpClient.Builder builder = new OkHttpClient.Builder()
                .dns(new PinnedDns())
                .protocols(List.of(Protocol.HTTP_1_1))
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(true)
                .proxySelector(selector(proxyMode, proxyHost, proxyPort, proxyBypassHosts));
        configureSsl(builder);
        return builder;
    }

    /**
     * 统一的代理选择器；所有出网客户端都必须经过这里，避免某个入口写死直连或写死代理。
     */
    public static ProxySelector selector(String proxyMode, String proxyHost, int proxyPort,
                                         Collection<String> proxyBypassHosts) {
        String mode = proxyMode == null ? "system" : proxyMode.trim().toLowerCase(Locale.ROOT);
        if ("direct".equals(mode)) {
            return ProxySelector.of(null);
        }
        ProxySelector upstream = "manual".equals(mode)
                && StringUtils.isNotBlank(proxyHost) && proxyPort > 0
                ? new HostProxySelector(proxyHost, proxyPort, proxyBypassHosts)
                : new SystemProxySelector(proxyBypassHosts);
        // 走代理时目标域名由上游代理解析，PinnedDns 管不到（SR-21）。
        // 本地转发层先解析并校验，再按 IP 交给上游，校验与连接使用同一次结果。
        return new PinnedLocalProxySelector(upstream);
    }

    public static ProxySelector createProxySelector(String proxyHost, int proxyPort,
                                                    Collection<String> proxyBypassHosts) {
        if (StringUtils.isBlank(proxyHost) || proxyPort <= 0) {
            return null;
        }
        return new HostProxySelector(proxyHost, proxyPort, proxyBypassHosts);
    }

    /**
     * 使用系统代理（Windows 的 WinINET 设置）并保留直连列表。
     * 供 java.net.http.HttpClient 这类自带默认选择器的客户端使用。
     */
    public static ProxySelector systemProxySelector(Collection<String> proxyBypassHosts) {
        return new SystemProxySelector(proxyBypassHosts);
    }

    public static SSLContext sslContext() {
        ensureSsl();
        return sslContext;
    }

    private static void configureSsl(OkHttpClient.Builder builder) {
        ensureSsl();
        if (sslSocketFactory != null && trustManager != null) {
            builder.sslSocketFactory(sslSocketFactory, trustManager);
        }
    }

    private static void ensureSsl() {
        if (sslSocketFactory == null || trustManager == null) {
            synchronized (SSL_LOCK) {
                if (sslSocketFactory == null || trustManager == null) {
                    try {
                        X509TrustManager merged = mergedTrustManager();
                        SSLContext context = SSLContext.getInstance("TLS");
                        context.init(null, new TrustManager[]{merged}, null);
                        trustManager = merged;
                        sslContext = context;
                        sslSocketFactory = context.getSocketFactory();
                    } catch (Exception ignored) {
                        // 自定义根证书不可用时回退到 JDK 默认信任链；留一条日志，
                        // 避免企业根证书未生效时只能看到 TLS 失败却查不到原因。
                        log.warn("加载系统根证书失败，回退到 JDK 默认信任链", ignored);
                    }
                }
            }
        }
    }

    private static X509TrustManager mergedTrustManager() throws Exception {
        List<X509TrustManager> managers = new ArrayList<>();
        managers.add(defaultTrustManager());
        try {
            KeyStore windowsRoot = KeyStore.getInstance("Windows-ROOT");
            windowsRoot.load(null, null);
            TrustManagerFactory factory = TrustManagerFactory.getInstance(
                    TrustManagerFactory.getDefaultAlgorithm());
            factory.init(windowsRoot);
            addTrustManager(factory, managers);
        } catch (Exception ignored) {
            // 非 Windows 或系统证书不可用时只使用 JDK 默认信任链
        }
        return new CompositeTrustManager(managers);
    }

    private static X509TrustManager defaultTrustManager() throws Exception {
        TrustManagerFactory factory = TrustManagerFactory.getInstance(
                TrustManagerFactory.getDefaultAlgorithm());
        factory.init((KeyStore) null);
        List<X509TrustManager> managers = new ArrayList<>();
        addTrustManager(factory, managers);
        if (managers.isEmpty()) {
            throw new IllegalStateException("default trust manager unavailable");
        }
        return managers.get(0);
    }

    private static void addTrustManager(TrustManagerFactory factory,
                                        List<X509TrustManager> managers) {
        for (TrustManager manager : factory.getTrustManagers()) {
            if (manager instanceof X509TrustManager x509) {
                managers.add(x509);
            }
        }
    }

    private static final class CompositeTrustManager implements X509TrustManager {

        private final List<X509TrustManager> managers;

        private CompositeTrustManager(List<X509TrustManager> managers) {
            this.managers = List.copyOf(managers);
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType)
                throws CertificateException {
            check(chain, authType, true);
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType)
                throws CertificateException {
            check(chain, authType, false);
        }

        private void check(X509Certificate[] chain, String authType, boolean client)
                throws CertificateException {
            CertificateException failure = null;
            for (X509TrustManager manager : managers) {
                try {
                    if (client) {
                        manager.checkClientTrusted(chain, authType);
                    } else {
                        manager.checkServerTrusted(chain, authType);
                    }
                    return;
                } catch (CertificateException e) {
                    failure = e;
                }
            }
            throw failure == null ? new CertificateException("certificate rejected") : failure;
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            List<X509Certificate> certificates = new ArrayList<>();
            for (X509TrustManager manager : managers) {
                certificates.addAll(List.of(manager.getAcceptedIssuers()));
            }
            return certificates.toArray(new X509Certificate[0]);
        }
    }

    private static final class HostProxySelector extends ProxySelector {

        private final Proxy proxy;

        private final List<String> bypassHosts;

        private HostProxySelector(String proxyHost, int proxyPort,
                                  Collection<String> proxyBypassHosts) {
            this.proxy = new Proxy(Proxy.Type.HTTP,
                    new InetSocketAddress(proxyHost, proxyPort));
            this.bypassHosts = proxyBypassHosts == null ? List.of()
                    : proxyBypassHosts.stream()
                            .filter(StringUtils::isNotBlank)
                            .map(host -> host.trim().toLowerCase(Locale.ROOT))
                            .toList();
        }

        @Override
        public List<Proxy> select(URI uri) {
            String host = uri == null || uri.getHost() == null
                    ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if (hostBypassed(host, bypassHosts)) {
                return List.of(Proxy.NO_PROXY);
            }
            return List.of(proxy);
        }

        @Override
        public void connectFailed(URI uri, SocketAddress address, IOException failure) {
            // 连接失败由调用方重试或降级处理
        }
    }

    /**
     * 把 JVM 的系统代理（Windows 的 WinINET 设置）包一层，保留直连列表。
     * 没有配置系统代理时等价于直连。
     */
    private static final class SystemProxySelector extends ProxySelector {

        private final List<String> bypassHosts;

        private final ProxySelector delegate;

        private SystemProxySelector(Collection<String> proxyBypassHosts) {
            this.bypassHosts = normalizeHosts(proxyBypassHosts);
            this.delegate = ProxySelector.getDefault();
        }

        @Override
        public List<Proxy> select(URI uri) {
            String host = uri == null || uri.getHost() == null
                    ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if (hostBypassed(host, bypassHosts) || delegate == null) {
                return List.of(Proxy.NO_PROXY);
            }
            try {
                List<Proxy> proxies = delegate.select(uri);
                return proxies == null || proxies.isEmpty() ? List.of(Proxy.NO_PROXY) : proxies;
            } catch (RuntimeException ignored) {
                return List.of(Proxy.NO_PROXY);
            }
        }

        @Override
        public void connectFailed(URI uri, SocketAddress address, IOException failure) {
            if (delegate != null) {
                delegate.connectFailed(uri, address, failure);
            }
        }
    }

    public static boolean hostBypassed(String host, Collection<String> patterns) {
        if (host == null || host.isEmpty() || patterns == null) {
            return false;
        }
        for (String pattern : patterns) {
            if (StringUtils.isBlank(pattern)) {
                continue;
            }
            String normalized = pattern.trim().toLowerCase(Locale.ROOT);
            String suffix = normalized.startsWith("*.") ? normalized.substring(1) : normalized;
            if (host.equals(suffix)
                    || (normalized.startsWith("*.") && host.endsWith(suffix))
                    || host.endsWith('.' + suffix)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> normalizeHosts(Collection<String> hosts) {
        return hosts == null ? List.of()
                : hosts.stream()
                        .filter(StringUtils::isNotBlank)
                        .map(host -> host.trim().toLowerCase(Locale.ROOT))
                        .toList();
    }
}
