package com.elaina.search.datasource.web.captcha;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.elaina.search.utils.text.JsonUtils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 验证 Cookie 过滤：只保留目标站点及其父域的 Cookie，避免把无关会话写进脚本存储。
 *
 * @author elaina
 */
class CaptchaCookieCollectorTest {

    @Test
    @DisplayName("命中目标主机和父域，跳过其他站点")
    void should_keep_only_target_site_cookies() {
        String raw = """
                [
                  {"name":"session","value":"abc","domain":".bing.com"},
                  {"name":"hostOnly","value":"1","domain":"cn.bing.com"},
                  {"name":"foreign","value":"x","domain":".google.com"}
                ]
                """;
        assertEquals("session=abc; hostOnly=1",
                CaptchaCookieCollector.toCookieHeader(JsonUtils.readTree(raw), "cn.bing.com"));
    }

    @Test
    @DisplayName("大小写和带点域名都能正确匹配")
    void should_match_case_insensitively() {
        String raw = """
                [{"name":"NID","value":"v","domain":".WWW.Google.COM"}]
                """;
        assertEquals("NID=v",
                CaptchaCookieCollector.toCookieHeader(JsonUtils.readTree(raw), "www.google.com"));
    }

    @Test
    @DisplayName("缺少名称或域名的条目被忽略，空值保留")
    void should_skip_invalid_entries() {
        String raw = """
                [
                  {"name":"","value":"x","domain":".pixiv.net"},
                  {"name":"noDomain","value":"x"},
                  {"name":"empty","value":"","domain":".pixiv.net"}
                ]
                """;
        assertEquals("empty=",
                CaptchaCookieCollector.toCookieHeader(JsonUtils.readTree(raw), "www.pixiv.net"));
    }

    @Test
    @DisplayName("父域不能反向包含子域")
    void should_not_match_child_domain_against_parent_host() {
        String raw = """
                [{"name":"a","value":"1","domain":".sub.example.com"}]
                """;
        assertEquals("",
                CaptchaCookieCollector.toCookieHeader(JsonUtils.readTree(raw), "example.com"));
    }

    @Test
    @DisplayName("空输入返回空串")
    void should_return_empty_for_blank_input() {
        assertEquals("", CaptchaCookieCollector.toCookieHeader(null, "example.com"));
        assertEquals("", CaptchaCookieCollector.toCookieHeader(JsonUtils.readTree("[]"), "example.com"));
        assertEquals("", CaptchaCookieCollector.toCookieHeader(JsonUtils.readTree("[]"), ""));
    }
}
