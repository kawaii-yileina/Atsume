package com.elaina.search.utils.http.proxy;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import com.elaina.search.utils.http.SsrfUtils;

import lombok.extern.slf4j.Slf4j;

/**
 * 本地固定 DNS 转发代理。
 *
 * 走系统/手动 HTTP 代理时，目标域名由上游代理解析，服务端的公网校验和代理实际连接
 * 用的不是同一次解析结果，攻击者可以用 DNS 重绑定把连接引到本机或内网（SR-21）。
 * 这里在本机起一个只监听回环地址的 HTTP 代理：先自己解析并校验目标地址，
 * 再按解析出的 IP 建立连接，最后把请求交给上游代理转发。上游只看到 IP，
 * 不再有机会重新解析域名，校验与连接使用同一次结果。
 *
 * 上游代理按“类型 + 地址”复用同一个本地实例；没有上游代理时不启用，直连仍由
 * {@code PinnedDns} 负责固定解析。
 *
 * @author elaina
 */
@Slf4j
public final class PinnedForwardProxy {

    private static final int CONNECT_TIMEOUT_MILLIS = 10_000;

    private static final int HEADER_TIMEOUT_MILLIS = 10_000;

    private static final int MAX_HEADER_BYTES = 16 * 1024;

    private static final int BUFFER_SIZE = 8 * 1024;

    private static final Map<String, PinnedForwardProxy> INSTANCES = new ConcurrentHashMap<>();

    private final Proxy upstream;

    private final TargetResolver resolver;

    private final ServerSocket listener;

    private final ExecutorService workers;

    private final AtomicLong connectionIds = new AtomicLong();

    /**
     * 目标解析策略。生产实现先解析、校验公网，再把同一批地址交给连接；
     * 测试实现可以映射到本机回环地址，避免真正访问公网。
     */
    public interface TargetResolver {
        /**
         * 返回可连接的地址列表；地址不合法或解析失败时抛 {@link IOException}。
         */
        List<InetAddress> resolve(String host) throws IOException;
    }

    /**
     * 生产解析策略：解析后必须全部是公网地址。
     */
    public static final TargetResolver PINNED_RESOLVER = host -> {
        InetAddress[] addresses = InetAddress.getAllByName(host);
        if (!SsrfUtils.isPublicAddress(addresses)) {
            throw new IOException("目标地址不是公网地址");
        }
        return List.of(addresses);
    };

    private PinnedForwardProxy(Proxy upstream, TargetResolver resolver) throws IOException {
        this.upstream = upstream;
        this.resolver = resolver;
        this.listener = new ServerSocket(0, 64, InetAddress.getLoopbackAddress());
        this.workers = Executors.newCachedThreadPool(daemonFactory());
        Thread acceptor = new Thread(this::acceptLoop, "pinned-proxy-" + listener.getLocalPort());
        acceptor.setDaemon(true);
        acceptor.start();
    }

    /**
     * 为指定上游代理取本地转发实例。绑定失败时返回 null，调用方回退到上游直连。
     */
    public static PinnedForwardProxy forUpstream(Proxy upstream) {
        if (upstream == null || upstream.type() == Proxy.Type.DIRECT) {
            return null;
        }
        InetSocketAddress address = (InetSocketAddress) upstream.address();
        String key = upstream.type() + "|" + address.getHostString() + ":" + address.getPort();
        try {
            return INSTANCES.computeIfAbsent(key,
                    ignored -> create(upstream, PINNED_RESOLVER));
        } catch (RuntimeException e) {
            log.warn("local pinned proxy unavailable, fallback to upstream, reason={}",
                    e.getMessage());
            return null;
        }
    }

    /**
     * 测试与诊断入口：允许注入目标解析策略。
     */
    static PinnedForwardProxy create(Proxy upstream, TargetResolver resolver) {
        try {
            return new PinnedForwardProxy(upstream, resolver);
        } catch (IOException e) {
            throw new IllegalStateException("本地代理启动失败: " + e.getMessage(), e);
        }
    }

    /**
     * 本地代理地址，已解析为回环地址，避免 OkHttp 再走一次 DNS。
     */
    public InetSocketAddress address() {
        return new InetSocketAddress(listener.getInetAddress(), listener.getLocalPort());
    }

    int port() {
        return listener.getLocalPort();
    }

    /**
     * 关闭本地监听与工作线程；只给单测使用，运行期实例随进程退出。
     */
    void shutdownForTest() {
        try {
            listener.close();
        } catch (IOException ignored) {
            // 已经关闭时忽略。
        }
        workers.shutdownNow();
    }

    private void acceptLoop() {
        while (!listener.isClosed()) {
            try {
                Socket client = listener.accept();
                workers.execute(() -> serve(client));
            } catch (IOException e) {
                if (!listener.isClosed()) {
                    log.debug("pinned proxy accept failed, reason={}", e.getMessage());
                }
            }
        }
    }

    private void serve(Socket client) {
        long id = connectionIds.incrementAndGet();
        boolean[] responseStarted = {false};
        try {
            client.setSoTimeout(HEADER_TIMEOUT_MILLIS);
            String header = readHeader(client.getInputStream());
            if (header == null) {
                respond(client, 400, "Bad Request");
                return;
            }
            String[] lines = header.split("\r\n");
            String[] requestLine = lines[0].split(" ");
            if (requestLine.length < 3) {
                respond(client, 400, "Bad Request");
                return;
            }
            String method = requestLine[0];
            String target = requestLine[1];
            if ("CONNECT".equalsIgnoreCase(method)) {
                tunnel(client, target, responseStarted);
            } else {
                forward(client, method, target, lines, responseStarted);
            }
        } catch (SocketTimeoutException e) {
            log.debug("pinned proxy header timeout, connection={}", id);
        } catch (IOException e) {
            log.debug("pinned proxy connection failed, connection={}, reason={}", id, e.getMessage());
            // 还没开始回传上游数据时，给客户端一个明确的网关错误；
            // 隧道已经建立后不能再往 TLS 流里写 HTTP 文本。
            if (!responseStarted[0]) {
                respond(client, 502, "Bad Gateway");
            }
        } catch (RuntimeException e) {
            // 未预期异常也要留下堆栈，否则连接被直接关闭时无从定位
            log.warn("pinned proxy request failed, connection={}", id, e);
            if (!responseStarted[0]) {
                respond(client, 502, "Bad Gateway");
            }
        } finally {
            closeQuietly(client);
        }
    }

    /**
     * CONNECT：建立隧道后双向转发，HTTPS 的 TLS 握手在隧道内端到端完成。
     */
    private void tunnel(Socket client, String authority, boolean[] responseStarted) throws IOException {
        TargetAddress target = parseAuthority(authority);
        try (Socket upstreamSocket = openUpstream(target)) {
            client.setSoTimeout(0);
            upstreamSocket.setSoTimeout(0);
            OutputStream clientOut = client.getOutputStream();
            clientOut.write("HTTP/1.1 200 Connection Established\r\n\r\n"
                    .getBytes(StandardCharsets.US_ASCII));
            clientOut.flush();
            responseStarted[0] = true;

            Thread reverse = new Thread(() -> {
                try {
                    pump(upstreamSocket.getInputStream(), clientOut);
                } catch (IOException ignored) {
                    // 任意一侧关闭都会让另一端读到 EOF，属于正常结束。
                } finally {
                    // 上游已经结束就同时关掉客户端连接。留着半死的隧道，OkHttp 会把它
                    // 当作可复用连接，下一次请求写进去只会拿到连接重置。
                    closeQuietly(client);
                    closeQuietly(upstreamSocket);
                }
            }, "pinned-proxy-reverse-" + target.host());
            reverse.setDaemon(true);
            reverse.start();
            try {
                pump(client.getInputStream(), upstreamSocket.getOutputStream());
            } finally {
                closeQuietly(upstreamSocket);
                closeQuietly(client);
            }
        }
    }

    /**
     * 普通 HTTP：改写为 origin-form 后转发，响应原样回传。
     */
    private void forward(Socket client, String method, String target, String[] headerLines,
                         boolean[] responseStarted) throws IOException {
        URI uri;
        try {
            uri = URI.create(target);
        } catch (IllegalArgumentException e) {
            respond(client, 400, "Bad Request");
            return;
        }
        if (!"http".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            respond(client, 400, "Bad Request");
            return;
        }
        // 本代理只服务应用自己的请求，OkHttp 的请求体都有 Content-Length；
        // 遇到分块上传直接拒绝，避免只转发请求头、请求体却静默丢失。
        if (hasChunkedBody(headerLines)) {
            respond(client, 411, "Length Required");
            return;
        }
        TargetAddress targetAddress = new TargetAddress(uri.getHost(),
                uri.getPort() > 0 ? uri.getPort() : 80);
        try (Socket upstreamSocket = openUpstream(targetAddress)) {
            client.setSoTimeout(0);
            upstreamSocket.setSoTimeout(0);
            String path = uri.getRawPath() == null || uri.getRawPath().isEmpty()
                    ? "/" : uri.getRawPath();
            if (uri.getRawQuery() != null) {
                path += "?" + uri.getRawQuery();
            }
            StringBuilder request = new StringBuilder();
            request.append(method).append(' ').append(path).append(" HTTP/1.1\r\n");
            for (int i = 1; i < headerLines.length; i++) {
                String line = headerLines[i];
                int colon = line.indexOf(':');
                if (colon <= 0) {
                    continue;
                }
                String name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                if (name.equals("proxy-connection") || name.equals("proxy-authorization")
                        || name.equals("connection")) {
                    continue;
                }
                request.append(line).append("\r\n");
            }
            request.append("Connection: close\r\n\r\n");
            OutputStream upstreamOut = upstreamSocket.getOutputStream();
            upstreamOut.write(request.toString().getBytes(StandardCharsets.UTF_8));
            upstreamOut.flush();
            copyRequestBody(client.getInputStream(), upstreamOut, headerLines);
            pump(upstreamSocket.getInputStream(), client.getOutputStream(), responseStarted);
        }
    }

    /**
     * 判断请求是否使用分块传输。分块体需要解析 chunk 边界，本代理不实现，
     * 直接拒绝比“悄悄丢掉请求体”安全。
     */
    private boolean hasChunkedBody(String[] headerLines) {
        for (int i = 1; i < headerLines.length; i++) {
            String line = headerLines[i];
            int colon = line.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            if ("transfer-encoding".equalsIgnoreCase(line.substring(0, colon).trim())) {
                return line.substring(colon + 1).toLowerCase(Locale.ROOT).contains("chunked");
            }
        }
        return false;
    }

    /**
     * 有 Content-Length 时把请求体转发完，避免 POST 被截断。
     */
    private void copyRequestBody(InputStream clientIn, OutputStream upstreamOut,
                                 String[] headerLines) throws IOException {
        long length = 0;
        for (int i = 1; i < headerLines.length; i++) {
            String line = headerLines[i];
            int colon = line.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            if ("content-length".equalsIgnoreCase(line.substring(0, colon).trim())) {
                try {
                    length = Long.parseLong(line.substring(colon + 1).trim());
                } catch (NumberFormatException e) {
                    throw new IOException("请求体长度非法");
                }
            }
        }
        if (length <= 0) {
            return;
        }
        byte[] buffer = new byte[BUFFER_SIZE];
        long remaining = length;
        while (remaining > 0) {
            int read = clientIn.read(buffer, 0, (int) Math.min(buffer.length, remaining));
            if (read < 0) {
                throw new EOFException("请求体不完整");
            }
            upstreamOut.write(buffer, 0, read);
            remaining -= read;
        }
        upstreamOut.flush();
    }

    /**
     * 按固定的 IP 建立连接。上游是 HTTP 代理时用 CONNECT 隧道；上游是 SOCKS 时
     * 直接交给 JDK 的 SOCKS 客户端，两种方式都不会让上游再解析域名。
     */
    private Socket openUpstream(TargetAddress target) throws IOException {
        List<InetAddress> addresses = resolver.resolve(target.host());
        if (addresses.isEmpty()) {
            throw new IOException("目标地址为空");
        }
        IOException failure = null;
        for (InetAddress address : addresses) {
            Socket socket = null;
            try {
                socket = connectPinned(address, target.port());
                return socket;
            } catch (IOException e) {
                if (socket != null) {
                    closeQuietly(socket);
                }
                failure = e;
            }
        }
        throw failure == null ? new IOException("目标地址不可达") : failure;
    }

    private Socket connectPinned(InetAddress address, int port) throws IOException {
        if (upstream == null || upstream.type() == Proxy.Type.DIRECT) {
            Socket socket = new Socket();
            socket.connect(new InetSocketAddress(address, port), CONNECT_TIMEOUT_MILLIS);
            return socket;
        }
        if (upstream.type() == Proxy.Type.SOCKS) {
            Socket socket = new Socket(upstream);
            socket.connect(new InetSocketAddress(address, port), CONNECT_TIMEOUT_MILLIS);
            return socket;
        }
        Socket socket = new Socket();
        InetSocketAddress upstreamAddress = (InetSocketAddress) upstream.address();
        try {
            socket.connect(upstreamAddress, CONNECT_TIMEOUT_MILLIS);
            socket.setSoTimeout(HEADER_TIMEOUT_MILLIS);
            String literal = address.getHostAddress();
            String authority = literal.contains(":")
                    ? "[" + literal + "]:" + port : literal + ":" + port;
            OutputStream out = socket.getOutputStream();
            out.write(("CONNECT " + authority + " HTTP/1.1\r\nHost: " + authority
                    + "\r\nProxy-Connection: keep-alive\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            String status = readHeader(socket.getInputStream());
            boolean accepted = status != null
                    && (status.startsWith("HTTP/1.1 200") || status.startsWith("HTTP/1.0 200"));
            if (!accepted) {
                throw new IOException("上游代理拒绝隧道");
            }
            socket.setSoTimeout(0);
            return socket;
        } catch (IOException e) {
            closeQuietly(socket);
            throw e;
        }
    }

    /**
     * 校验并解析 CONNECT 的 host:port；端口缺失按 443 处理。
     */
    private TargetAddress parseAuthority(String authority) throws IOException {
        if (authority == null || authority.isBlank()) {
            throw new IOException("CONNECT 目标为空");
        }
        String host;
        int port = 443;
        if (authority.startsWith("[")) {
            int end = authority.indexOf(']');
            if (end < 0) {
                throw new IOException("CONNECT 目标非法");
            }
            host = authority.substring(1, end);
            if (authority.length() > end + 2) {
                port = parsePort(authority.substring(end + 2));
            }
        } else {
            int colon = authority.lastIndexOf(':');
            if (colon > 0 && authority.indexOf(':') == colon) {
                host = authority.substring(0, colon);
                port = parsePort(authority.substring(colon + 1));
            } else {
                host = authority;
            }
        }
        if (host.isBlank() || port <= 0 || port > 65535) {
            throw new IOException("CONNECT 目标非法");
        }
        return new TargetAddress(host, port);
    }

    private int parsePort(String value) throws IOException {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new IOException("CONNECT 端口非法");
        }
    }

    private String readHeader(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int tail = 0;
        while (out.size() < MAX_HEADER_BYTES) {
            int current = input.read();
            if (current < 0) {
                throw new EOFException("请求头不完整");
            }
            out.write(current);
            tail = (tail << 8) | current;
            if (tail == 0x0D0A0D0A) {
                return out.toString(StandardCharsets.ISO_8859_1);
            }
        }
        throw new IOException("请求头超长");
    }

    private void pump(InputStream input, OutputStream output) throws IOException {
        pump(input, output, null);
    }

    /**
     * 转发数据。
     *
     * 传入 {@code responseStarted} 时在回传首块数据前置位：只有真的开始向客户端
     * 写响应，才不能再补发 502，否则客户端会收到半个响应接一段错误页。
     */
    private void pump(InputStream input, OutputStream output, boolean[] responseStarted)
            throws IOException {
        byte[] buffer = new byte[BUFFER_SIZE];
        int read;
        while ((read = input.read(buffer)) >= 0) {
            if (responseStarted != null) {
                responseStarted[0] = true;
            }
            output.write(buffer, 0, read);
            output.flush();
        }
    }

    private void respond(Socket client, int status, String reason) {
        try {
            OutputStream out = client.getOutputStream();
            out.write(("HTTP/1.1 " + status + " " + reason
                    + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            out.flush();
        } catch (IOException ignored) {
            // 客户端可能已经断开，不需要再处理。
        }
    }

    private void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            // 关闭失败不影响调用方。
        }
    }

    private static ThreadFactory daemonFactory() {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, "pinned-proxy-worker-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }

    /**
     * 已解析的目标地址。
     */
    private record TargetAddress(String host, int port) {
    }
}
