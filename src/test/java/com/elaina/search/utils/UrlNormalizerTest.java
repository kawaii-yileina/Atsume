package com.elaina.search.utils;
import com.elaina.search.utils.text.UrlNormalizer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * URL 规范化测试（A4.2 跨源去重的基础）
 *
 * @author elaina
 */
class UrlNormalizerTest {

    @Test
    @DisplayName("协议/主机/末尾斜杠/追踪参数/片段被归一")
    void should_normalize_common_variants() {
        String first = UrlNormalizer.normalize("http://www.Example.com/a/?utm_source=x&b=2&a=1#frag");
        String second = UrlNormalizer.normalize("https://example.com/a?a=1&b=2");
        assertEquals(second, first);
        assertEquals("https://example.com/a?a=1&b=2", first);
    }

    @Test
    @DisplayName("非默认端口保留，查询参数顺序不影响结果")
    void should_keep_non_default_port_and_sort_query() {
        assertEquals("https://example.com:8443/path?x=1&y=2",
                UrlNormalizer.normalize("https://example.com:8443/path?y=2&x=1&gclid=abc"));
    }

    @Test
    @DisplayName("非 http/https 地址返回空串（视为无效链接）")
    void should_reject_invalid_scheme() {
        assertEquals("", UrlNormalizer.normalize("javascript:alert(1)"));
        assertEquals("", UrlNormalizer.normalize("ftp://example.com/a"));
        assertEquals("", UrlNormalizer.normalize(""));
        assertEquals("", UrlNormalizer.normalize(null));
        assertFalse(UrlNormalizer.isHttpUrl("javascript:alert(1)"));
        assertTrue(UrlNormalizer.isHttpUrl("https://example.com/a"));
    }

    @Test
    @DisplayName("未编码空格可被宽松解析")
    void should_tolerate_space() {
        assertEquals("https://example.com/a%20b", UrlNormalizer.normalize("https://example.com/a b"));
    }
}
