package com.elaina.search.datasource.web.browser;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CDP 逐请求拦截策略：只有公网 http/https 请求允许放行。
 *
 * 这是“盲 SSRF”的修复点：地址在请求发出前就被校验，内网、本机、元数据地址
 * 直接以 BlockedByClient 失败，Chrome 不会再连过去。
 *
 * @author elaina
 */
class BrowserRequestPolicyTest {

    @Test
    @DisplayName("公网 http/https 子资源放行")
    void should_allow_public_requests() {
        assertTrue(BrowserRequestPolicy.isAllowedRequest("https://8.8.8.8/app.js"));
        assertTrue(BrowserRequestPolicy.isAllowedRequest("http://8.8.8.8/logo.png"));
        assertTrue(BrowserRequestPolicy.isAllowedRequest("https://1.1.1.1:8443/a.css?x=1"));
    }

    @Test
    @DisplayName("本机、内网、链路本地、IPv6 回环一律拦截")
    void should_block_private_targets() {
        assertFalse(BrowserRequestPolicy.isAllowedRequest("http://127.0.0.1:8080/admin"));
        assertFalse(BrowserRequestPolicy.isAllowedRequest("http://localhost/"));
        assertFalse(BrowserRequestPolicy.isAllowedRequest("http://10.1.2.3/"));
        assertFalse(BrowserRequestPolicy.isAllowedRequest("http://192.168.0.1/"));
        assertFalse(BrowserRequestPolicy.isAllowedRequest("http://172.16.0.1/"));
        assertFalse(BrowserRequestPolicy.isAllowedRequest("http://169.254.169.254/latest/meta-data"));
        assertFalse(BrowserRequestPolicy.isAllowedRequest("http://[::1]/"));
    }

    @Test
    @DisplayName("非 http/https、空地址和非法地址全部拦截")
    void should_block_non_http_schemes() {
        assertFalse(BrowserRequestPolicy.isAllowedRequest("file:///C:/Windows/win.ini"));
        assertFalse(BrowserRequestPolicy.isAllowedRequest("data:text/html,<h1>x</h1>"));
        assertFalse(BrowserRequestPolicy.isAllowedRequest("about:blank"));
        assertFalse(BrowserRequestPolicy.isAllowedRequest("chrome://version"));
        assertFalse(BrowserRequestPolicy.isAllowedRequest("javascript:alert(1)"));
        assertFalse(BrowserRequestPolicy.isAllowedRequest(""));
        assertFalse(BrowserRequestPolicy.isAllowedRequest(null));
        assertFalse(BrowserRequestPolicy.isAllowedRequest("http://"));
    }
}
