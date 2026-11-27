package com.elaina.search.script;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 凭据主机匹配规则：只允许同主机或子域，后缀相似和任意主机都必须拒绝。
 */
class CredentialHostsTest {

    @Test
    void 同主机和子域可以用同一份凭据() {
        assertTrue(CredentialHosts.covers("www.pixiv.net", "www.pixiv.net"));
        assertTrue(CredentialHosts.covers("accounts.pixiv.net", "pixiv.net"));
        assertTrue(CredentialHosts.covers("WWW.PIXIV.NET", "www.pixiv.net"));
    }

    @Test
    void 无关站点不能借用凭据() {
        assertFalse(CredentialHosts.covers("evil.example", "www.pixiv.net"));
        assertFalse(CredentialHosts.covers("i.pximg.net", "www.pixiv.net"));
        // 后缀相似但不是子域
        assertFalse(CredentialHosts.covers("evilexample.com", "example.com"));
        assertFalse(CredentialHosts.covers("example.com.evil.com", "example.com"));
    }

    @Test
    void 空值和控制字符不参与匹配() {
        assertFalse(CredentialHosts.covers(null, "example.com"));
        assertFalse(CredentialHosts.covers("example.com", ""));
        assertFalse(CredentialHosts.covers("example.com\r\nX: y", "example.com"));
        assertNull(CredentialHosts.normalize(" "));
        assertNull(CredentialHosts.normalize("https://example.com/path"));
        assertNull(CredentialHosts.normalize("user@example.com"));
    }

    @Test
    void 归一化会去掉端口方括号和末尾的点() {
        assertEquals("example.com", CredentialHosts.normalize(" Example.COM. "));
        assertEquals("example.com", CredentialHosts.normalize("example.com:443"));
        assertEquals("::1", CredentialHosts.normalize("[::1]:8080"));
    }
}
