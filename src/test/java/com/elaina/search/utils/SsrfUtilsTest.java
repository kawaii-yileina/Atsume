package com.elaina.search.utils;
import com.elaina.search.utils.http.SsrfUtils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SSRF 防护工具测试（用 IP 字面量，不触发 DNS）
 *
 * @author elaina
 */
class SsrfUtilsTest {

    @Test
    @DisplayName("内网/环回/链路本地/元数据地址一律拒绝")
    void should_block_private_and_metadata() {
        assertFalse(SsrfUtils.isPublicAddress("127.0.0.1"));
        assertFalse(SsrfUtils.isPublicAddress("10.0.0.1"));
        assertFalse(SsrfUtils.isPublicAddress("192.168.1.1"));
        assertFalse(SsrfUtils.isPublicAddress("169.254.169.254"));
        assertFalse(SsrfUtils.isPublicAddress("::1"));
        assertFalse(SsrfUtils.isPublicAddress(""));
    }

    @Test
    @DisplayName("公网地址放行")
    void should_allow_public() {
        assertTrue(SsrfUtils.isPublicAddress("8.8.8.8"));
    }
}
