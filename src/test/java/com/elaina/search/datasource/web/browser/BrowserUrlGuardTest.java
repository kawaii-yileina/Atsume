package com.elaina.search.datasource.web.browser;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 浏览器最终地址校验：只允许公网 http/https。
 *
 * @author elaina
 */
class BrowserUrlGuardTest {

    @Test
    @DisplayName("本机与内网地址一律拒绝")
    void should_reject_local_and_private_addresses() {
        assertFalse(BrowserUrlGuard.isSafeFinalUrl("http://127.0.0.1:8080/admin"));
        assertFalse(BrowserUrlGuard.isSafeFinalUrl("http://localhost/admin"));
        assertFalse(BrowserUrlGuard.isSafeFinalUrl("http://10.0.0.1/"));
        assertFalse(BrowserUrlGuard.isSafeFinalUrl("http://192.168.1.1/"));
        assertFalse(BrowserUrlGuard.isSafeFinalUrl("http://169.254.169.254/latest/meta-data"));
        assertFalse(BrowserUrlGuard.isSafeFinalUrl("http://[::1]/"));
    }

    @Test
    @DisplayName("非 http/https 协议拒绝")
    void should_reject_non_http_schemes() {
        assertFalse(BrowserUrlGuard.isSafeFinalUrl("file:///C:/Windows/win.ini"));
        assertFalse(BrowserUrlGuard.isSafeFinalUrl("about:blank"));
        assertFalse(BrowserUrlGuard.isSafeFinalUrl("data:text/html,<h1>x</h1>"));
        assertFalse(BrowserUrlGuard.isSafeFinalUrl(""));
        assertFalse(BrowserUrlGuard.isSafeFinalUrl(null));
    }

    @Test
    @DisplayName("公网字面量地址允许")
    void should_allow_public_literal_address() {
        assertTrue(BrowserUrlGuard.isSafeFinalUrl("https://8.8.8.8/"));
    }
}
