package com.elaina.search.utils.http.egress;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.EOFException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 网络失败分类测试：连接重置可重试，站点级不可达才计入源站故障。
 *
 * @author elaina
 */
class NetworkRetryTest {

    @Test
    @DisplayName("连接重置和提前 EOF 判定为可重试")
    void should_treat_reset_and_eof_as_retryable() {
        assertTrue(NetworkRetry.isConnectionReset(new SocketException("Connection reset")));
        assertTrue(NetworkRetry.isConnectionReset(new EOFException("unexpected end of stream")));
        assertTrue(NetworkRetry.isConnectionReset(new IOException("failed",
                new SocketException("Broken pipe"))));
    }

    @Test
    @DisplayName("DNS 失败、连接拒绝和超时不属于连接重置")
    void should_not_treat_host_failures_as_reset() {
        assertFalse(NetworkRetry.isConnectionReset(new UnknownHostException("example.com")));
        assertFalse(NetworkRetry.isConnectionReset(new ConnectException("Connection refused")));
        assertFalse(NetworkRetry.isConnectionReset(new SocketTimeoutException("read timed out")));
    }

    @Test
    @DisplayName("只有站点级失败才算源站不可达")
    void should_classify_host_unreachable() {
        assertTrue(NetworkRetry.isHostUnreachable(new UnknownHostException("example.com")));
        assertTrue(NetworkRetry.isHostUnreachable(new ConnectException("Connection refused")));
        assertTrue(NetworkRetry.isHostUnreachable(
                new SocketTimeoutException("connect timed out")));
        assertFalse(NetworkRetry.isHostUnreachable(new SocketException("Connection reset")));
        assertFalse(NetworkRetry.isHostUnreachable(new SocketTimeoutException("read timed out")));
    }

    @Test
    @DisplayName("失败描述带上最底层异常类型和消息")
    void should_describe_deepest_cause() {
        String description = NetworkRetry.describe(
                new IOException("request failed", new SocketException("Connection reset")));

        assertTrue(description.contains("SocketException"), description);
        assertTrue(description.contains("Connection reset"), description);
    }
}
