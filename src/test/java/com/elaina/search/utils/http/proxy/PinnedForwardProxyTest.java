package com.elaina.search.utils.http.proxy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 本地固定 DNS 转发代理：验证 CONNECT 隧道、普通 HTTP 转发、内网拒绝和上游链路。
 *
 * 这些测试使用回环地址，但只通过注入的测试解析器放行；生产解析器必须拒绝回环，
 * 对应“内网地址被拒绝”的用例。
 *
 * @author elaina
 */
class PinnedForwardProxyTest {

    private final List<AutoCloseable> closeables = new java.util.ArrayList<>();

    @AfterEach
    void tearDown() throws Exception {
        for (AutoCloseable closeable : closeables) {
            closeable.close();
        }
    }

    /**
     * 测试专用解析器：只放行 test.local，映射到本机回环地址。
     */
    private static final PinnedForwardProxy.TargetResolver TEST_RESOLVER = host -> {
        if ("test.local".equals(host)) {
            return List.of(InetAddress.getLoopbackAddress());
        }
        throw new IOException("测试中不允许解析的主机: " + host);
    };

    @Test
    @DisplayName("普通 HTTP 请求按解析出的地址转发，响应原样回传")
    void should_forward_plain_http_request() throws Exception {
        ServerSocket target = startHttpTarget("world");
        PinnedForwardProxy proxy = PinnedForwardProxy.create(null, TEST_RESOLVER);
        closeables.add(proxy::shutdownForTest);

        String response = send(proxy.port(), "GET http://test.local:" + target.getLocalPort()
                + "/hello HTTP/1.1\r\nHost: test.local\r\nConnection: close\r\n\r\n");

        assertTrue(response.startsWith("HTTP/1.1 200"), response);
        assertTrue(response.endsWith("world"), response);
    }

    @Test
    @DisplayName("CONNECT 建立隧道后可双向传输")
    void should_tunnel_connect() throws Exception {
        ServerSocket echo = startEchoServer();
        PinnedForwardProxy proxy = PinnedForwardProxy.create(null, TEST_RESOLVER);
        closeables.add(proxy::shutdownForTest);

        try (Socket client = new Socket(InetAddress.getLoopbackAddress(), proxy.port())) {
            client.setSoTimeout(5000);
            OutputStream out = client.getOutputStream();
            out.write(("CONNECT test.local:" + echo.getLocalPort()
                    + " HTTP/1.1\r\nHost: test.local\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            String header = readHeader(client.getInputStream());
            assertTrue(header.startsWith("HTTP/1.1 200"), header);

            out.write("ping".getBytes(StandardCharsets.US_ASCII));
            out.flush();
            byte[] echoed = client.getInputStream().readNBytes(4);
            assertEquals("ping", new String(echoed, StandardCharsets.US_ASCII));
        }
    }

    @Test
    @DisplayName("上游关闭隧道后客户端连接随之关闭，避免复用已失效的连接")
    void should_close_client_when_upstream_ends() throws Exception {
        ServerSocket closing = startClosingServer("bye");
        PinnedForwardProxy proxy = PinnedForwardProxy.create(null, TEST_RESOLVER);
        closeables.add(proxy::shutdownForTest);

        try (Socket client = new Socket(InetAddress.getLoopbackAddress(), proxy.port())) {
            client.setSoTimeout(5000);
            OutputStream out = client.getOutputStream();
            out.write(("CONNECT test.local:" + closing.getLocalPort()
                    + " HTTP/1.1\r\nHost: test.local\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            InputStream input = client.getInputStream();
            assertTrue(readHeader(input).startsWith("HTTP/1.1 200"));
            assertEquals("bye", new String(input.readNBytes(3), StandardCharsets.US_ASCII));
            // 上游已经结束，客户端必须读到 EOF，而不是一直挂到超时
            assertEquals(-1, input.read());
        }
    }

    @Test
    @DisplayName("生产解析器拒绝本机与内网地址，返回 502")
    void should_reject_private_target() throws Exception {
        ServerSocket echo = startEchoServer();
        PinnedForwardProxy proxy = PinnedForwardProxy.create(null,
                PinnedForwardProxy.PINNED_RESOLVER);
        closeables.add(proxy::shutdownForTest);

        String response = send(proxy.port(), "CONNECT 127.0.0.1:" + echo.getLocalPort()
                + " HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n");
        assertTrue(response.startsWith("HTTP/1.1 502"), response);
    }

    @Test
    @DisplayName("走上游代理时只把解析后的 IP 交给上游，不再让上游解析域名")
    void should_use_pinned_ip_with_upstream_proxy() throws Exception {
        ServerSocket echo = startEchoServer();
        AtomicReference<String> authority = new AtomicReference<>();
        ServerSocket upstream = startUpstreamProxy(authority);

        Proxy upstreamProxy = new Proxy(Proxy.Type.HTTP,
                new InetSocketAddress(InetAddress.getLoopbackAddress(), upstream.getLocalPort()));
        PinnedForwardProxy proxy = PinnedForwardProxy.create(upstreamProxy, TEST_RESOLVER);
        closeables.add(proxy::shutdownForTest);

        try (Socket client = new Socket(InetAddress.getLoopbackAddress(), proxy.port())) {
            client.setSoTimeout(5000);
            OutputStream out = client.getOutputStream();
            out.write(("CONNECT test.local:" + echo.getLocalPort()
                    + " HTTP/1.1\r\nHost: test.local\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            String header = readHeader(client.getInputStream());
            assertTrue(header.startsWith("HTTP/1.1 200"), header);

            out.write("pong".getBytes(StandardCharsets.US_ASCII));
            out.flush();
            assertEquals("pong", new String(client.getInputStream().readNBytes(4),
                    StandardCharsets.US_ASCII));
        }
        assertTrue(authority.get() != null && authority.get().startsWith("127.0.0.1:"),
                "上游应收到固定后的 IP，而不是域名: " + authority.get());
    }

    @Test
    @DisplayName("OkHttp 经本地代理访问时能正常拿到响应")
    void should_work_through_okhttp_client() throws Exception {
        ServerSocket target = startHttpTarget("okhttp");
        PinnedForwardProxy proxy = PinnedForwardProxy.create(null, TEST_RESOLVER);
        closeables.add(proxy::shutdownForTest);

        okhttp3.OkHttpClient client = new okhttp3.OkHttpClient.Builder()
                .proxy(new Proxy(Proxy.Type.HTTP, proxy.address()))
                .dns(new com.elaina.search.utils.http.PinnedDns())
                .build();
        okhttp3.Request request = new okhttp3.Request.Builder()
                .url("http://test.local:" + target.getLocalPort() + "/hello")
                .build();
        try (okhttp3.Response response = client.newCall(request).execute()) {
            assertEquals(200, response.code());
            assertEquals("okhttp", response.body().string());
        }
    }

    private String send(int proxyPort, String request) throws IOException {
        try (Socket client = new Socket(InetAddress.getLoopbackAddress(), proxyPort)) {
            client.setSoTimeout(5000);
            client.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
            client.getOutputStream().flush();
            return new String(client.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private ServerSocket startHttpTarget(String body) throws IOException {
        ServerSocket server = new ServerSocket(0, 16, InetAddress.getLoopbackAddress());
        Thread thread = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket socket = server.accept()) {
                    readHeader(socket.getInputStream());
                    byte[] payload = body.getBytes(StandardCharsets.UTF_8);
                    socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: "
                            + payload.length + "\r\nConnection: close\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().write(payload);
                    socket.getOutputStream().flush();
                } catch (IOException ignored) {
                    return;
                }
            }
        }, "test-http-target");
        thread.setDaemon(true);
        thread.start();
        closeables.add(server::close);
        return server;
    }

    /**
     * 接受连接后写一段数据并立刻关闭，用来模拟上游主动结束隧道。
     */
    private ServerSocket startClosingServer(String body) throws IOException {
        ServerSocket server = new ServerSocket(0, 16, InetAddress.getLoopbackAddress());
        Thread thread = new Thread(() -> {
            try (Socket socket = server.accept()) {
                socket.getOutputStream().write(body.getBytes(StandardCharsets.US_ASCII));
                socket.getOutputStream().flush();
            } catch (IOException ignored) {
                // 测试结束或连接被提前关闭都属于正常情况
            }
        }, "test-closing-target");
        thread.setDaemon(true);
        thread.start();
        closeables.add(server::close);
        return server;
    }

    private ServerSocket startEchoServer() throws IOException {
        ServerSocket server = new ServerSocket(0, 16, InetAddress.getLoopbackAddress());
        Thread thread = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket socket = server.accept()) {
                    InputStream input = socket.getInputStream();
                    OutputStream output = socket.getOutputStream();
                    byte[] buffer = new byte[1024];
                    int read;
                    while ((read = input.read(buffer)) >= 0) {
                        output.write(buffer, 0, read);
                        output.flush();
                    }
                } catch (IOException ignored) {
                    return;
                }
            }
        }, "test-echo");
        thread.setDaemon(true);
        thread.start();
        closeables.add(server::close);
        return server;
    }

    /**
     * 极简上游 HTTP 代理：只实现 CONNECT 隧道，记录收到的目标地址。
     */
    private ServerSocket startUpstreamProxy(AtomicReference<String> authority) throws IOException {
        ServerSocket server = new ServerSocket(0, 16, InetAddress.getLoopbackAddress());
        Thread thread = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket socket = server.accept()) {
                    String header = readHeader(socket.getInputStream());
                    String[] requestLine = header.split("\r\n")[0].split(" ");
                    if (requestLine.length < 2 || !"CONNECT".equalsIgnoreCase(requestLine[0])) {
                        return;
                    }
                    String target = requestLine[1];
                    authority.set(target);
                    int colon = target.lastIndexOf(':');
                    String host = target.substring(0, colon);
                    int port = Integer.parseInt(target.substring(colon + 1));
                    try (Socket targetSocket = new Socket(host, port)) {
                        socket.getOutputStream().write(
                                "HTTP/1.1 200 Connection Established\r\n\r\n"
                                        .getBytes(StandardCharsets.US_ASCII));
                        socket.getOutputStream().flush();
                        Thread reverse = new Thread(() -> transfer(targetSocket, socket));
                        reverse.setDaemon(true);
                        reverse.start();
                        transfer(socket, targetSocket);
                    }
                } catch (IOException ignored) {
                    return;
                }
            }
        }, "test-upstream-proxy");
        thread.setDaemon(true);
        thread.start();
        closeables.add(server::close);
        return server;
    }

    private void transfer(Socket from, Socket to) {
        try {
            from.getInputStream().transferTo(to.getOutputStream());
            to.getOutputStream().flush();
        } catch (IOException ignored) {
            // 任意一端关闭都是正常结束。
        }
    }

    private static String readHeader(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int tail = 0;
        while (out.size() < 16 * 1024) {
            int current = input.read();
            if (current < 0) {
                break;
            }
            out.write(current);
            tail = (tail << 8) | current;
            if (tail == 0x0D0A0D0A) {
                break;
            }
        }
        return out.toString(StandardCharsets.ISO_8859_1);
    }
}
