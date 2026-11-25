package com.elaina.search.utils.http.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * URL 校验规则测试：只验证规则本身，不涉及各业务方的错误码。
 *
 * @author elaina
 */
class UrlSafetyTest {

    private static final String PUBLIC_IP = "93.184.216.34";

    private UrlPolicy.Builder policy() {
        return UrlPolicy.builder(UrlMessages.of("测试地址"))
                .hostRule(host -> Set.of("example.com", PUBLIC_IP).contains(host));
    }

    @Test
    @DisplayName("空地址、非法地址、缺少主机都被拒绝")
    void should_reject_empty_malformed_and_missing_host() {
        UrlPolicy policy = policy().build();

        assertEquals(UrlRejectedException.Reason.EMPTY,
                assertThrows(UrlRejectedException.class,
                        () -> UrlSafety.require("  ", policy)).reason());
        assertEquals(UrlRejectedException.Reason.MALFORMED,
                assertThrows(UrlRejectedException.class,
                        () -> UrlSafety.require("http://exa mple.com", policy)).reason());
        assertEquals(UrlRejectedException.Reason.MISSING_HOST,
                assertThrows(UrlRejectedException.class,
                        () -> UrlSafety.require("http:///path", policy)).reason());
    }

    @Test
    @DisplayName("协议不在策略内时拒绝")
    void should_reject_unsupported_scheme() {
        UrlPolicy policy = policy().httpsOnly().build();

        UrlRejectedException error = assertThrows(UrlRejectedException.class,
                () -> UrlSafety.require("http://example.com/x", policy));
        assertEquals(UrlRejectedException.Reason.SCHEME, error.reason());
        assertTrue(error.getMessage().contains("协议不合法"));
    }

    @Test
    @DisplayName("主机不在白名单时拒绝并标记为禁止类")
    void should_reject_host_not_allowed() {
        UrlPolicy policy = policy().build();

        UrlRejectedException error = assertThrows(UrlRejectedException.class,
                () -> UrlSafety.require("https://evil.com/x", policy));
        assertEquals(UrlRejectedException.Reason.HOST_NOT_ALLOWED, error.reason());
        assertTrue(error.forbidden());
        assertTrue(error.getMessage().contains("evil.com"));
    }

    @Test
    @DisplayName("白名单命中的内网地址仍然被 SSRF 拦截")
    void should_reject_private_address_even_if_allowlisted() {
        UrlPolicy policy = UrlPolicy.builder(UrlMessages.of("测试地址"))
                .hostRule(host -> host.equals("127.0.0.1"))
                .build();

        UrlRejectedException error = assertThrows(UrlRejectedException.class,
                () -> UrlSafety.require("http://127.0.0.1/x", policy));
        assertEquals(UrlRejectedException.Reason.PRIVATE_ADDRESS, error.reason());
        assertTrue(error.getMessage().contains("内网"));
    }

    @Test
    @DisplayName("声明跳过公网检查时允许内网地址，只用于代码写死的目标")
    void should_allow_private_address_when_check_skipped() {
        UrlPolicy policy = UrlPolicy.builder(UrlMessages.of("测试地址"))
                .hostRule(host -> host.equals("127.0.0.1"))
                .skipPublicAddressCheck()
                .build();

        URI uri = UrlSafety.require("http://127.0.0.1/x", policy);

        assertEquals("127.0.0.1", uri.getHost());
    }

    @Test
    @DisplayName("开启升级时 http 变 https，路径和查询保持不变")
    void should_upgrade_http_to_https_without_touching_query() {
        UrlPolicy policy = policy().upgradeHttpToHttps().build();

        URI uri = UrlSafety.require(
                "http://" + PUBLIC_IP + "/a?next=http://inner/x", policy);

        assertEquals("https", uri.getScheme());
        assertEquals("/a", uri.getPath());
        assertEquals("next=http://inner/x", uri.getQuery());
    }

    @Test
    @DisplayName("主机名统一小写后再做白名单判断")
    void should_normalize_host_case() {
        UrlPolicy policy = UrlPolicy.builder(UrlMessages.of("测试地址"))
                .hostRule(host -> host.equals("example.com"))
                .build();

        URI uri = UrlSafety.require("https://EXAMPLE.COM/x", policy);

        assertFalse(uri.getHost().isEmpty());
        assertEquals("example.com", UrlPolicy.normalizeHost(uri.getHost()));
    }
}
