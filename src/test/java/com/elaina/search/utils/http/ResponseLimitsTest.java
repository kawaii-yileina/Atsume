package com.elaina.search.utils.http;

import java.io.ByteArrayInputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 响应体限量与文本解码测试。
 *
 * @author elaina
 */
class ResponseLimitsTest {

    @Test
    @DisplayName("正好等于上限时允许，超过 1 字节即拒绝")
    void should_reject_only_when_body_exceeds_limit() throws Exception {
        byte[] body = "12345".getBytes(StandardCharsets.UTF_8);
        assertEquals("12345", ResponseLimits.readText(
                new ByteArrayInputStream(body), 5));
        assertThrows(ResponseLimits.ResponseTooLargeException.class,
                () -> ResponseLimits.readText(new ByteArrayInputStream(body), 4));
    }

    @Test
    @DisplayName("空响应返回空字符串")
    void should_decode_empty_body() throws Exception {
        assertEquals("", ResponseLimits.readText(new ByteArrayInputStream(new byte[0]), 10));
    }

    @Test
    @DisplayName("按响应头 charset 解码 GBK")
    void should_decode_gbk_from_content_type() throws Exception {
        byte[] gbk = "中文标题".getBytes(Charset.forName("GBK"));
        assertEquals("中文标题", ResponseLimits.decode(gbk, "text/html; charset=gbk"));
    }

    @Test
    @DisplayName("GB2312 声明按 GBK 解码，避免生僻字变替换符")
    void should_decode_gb2312_as_gbk() throws Exception {
        byte[] gbk = "中文标题".getBytes(Charset.forName("GBK"));
        assertEquals("中文标题", ResponseLimits.decode(gbk, "text/html; charset=gb2312"));
    }

    @Test
    @DisplayName("响应头缺失 charset 时从 HTML meta 嗅探")
    void should_sniff_meta_charset() throws Exception {
        String html = "<html><head><meta charset=\"gbk\"></head><body>中文</body></html>";
        byte[] bytes = html.getBytes(Charset.forName("GBK"));
        assertEquals(html, ResponseLimits.decode(bytes, "text/html"));
    }

    @Test
    @DisplayName("未知 charset 回落 UTF-8，不抛异常")
    void should_fallback_when_charset_unknown() {
        assertEquals("abc", ResponseLimits.decode(
                "abc".getBytes(StandardCharsets.UTF_8),
                "text/plain; charset=not-a-real-charset"));
    }

    @Test
    @DisplayName("UTF-8 BOM 能被识别并去掉前缀")
    void should_detect_utf8_bom() {
        byte[] body = new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'a', 'b'};
        assertEquals("ab", ResponseLimits.decode(body, "text/plain"));
    }
}
