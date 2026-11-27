package com.elaina.search.script.engine;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 人工验证 Cookie 本地缓存测试：读写、覆盖、脚本隔离和主机隔离。
 */
class ScriptCookieStoreTest {

    private final ScriptCookieStore store = new ScriptCookieStore();

    @Test
    void saves_and_reads_cookie_state_for_same_host() {
        store.save("age", "www.age.com", "a=1", "ua");
        assertEquals("a=1", store.cookieHeader("age", "www.age.com"));
        assertEquals("ua", store.userAgent("age", "www.age.com"));
    }

    @Test
    void subdomain_can_use_parent_cookie() {
        store.save("age", "age.com", "a=1", "ua");

        assertEquals("a=1", store.cookieHeader("age", "www.age.com"));
        assertEquals("a=1", store.cookieHeader("age", "age.com"));
    }

    @Test
    void unrelated_host_does_not_receive_cookie() {
        store.save("age", "www.age.com", "a=1", "ua");

        assertEquals("", store.cookieHeader("age", "evil.example"));
        assertEquals("", store.cookieHeader("age", "age.com.evil.example"));
        assertEquals("", store.cookieHeader("age", ""));
    }

    @Test
    void latest_cookie_replaces_previous_state_on_same_host() {
        store.save("age", "www.age.com", "a=1", "ua-1");
        store.save("age", "www.age.com", "a=2", "ua-2");
        assertEquals("a=2", store.cookieHeader("age", "www.age.com"));
        assertEquals("ua-2", store.userAgent("age", "www.age.com"));
    }

    @Test
    void different_sources_do_not_share_cookie() {
        store.save("age", "www.age.com", "a=7", "ua-7");
        store.save("pixiv", "www.pixiv.net", "a=8", "ua-8");

        assertEquals("a=7", store.cookieHeader("age", "www.age.com"));
        assertEquals("a=8", store.cookieHeader("pixiv", "www.pixiv.net"));
        assertEquals("", store.cookieHeader("age", "www.pixiv.net"));
    }

    @Test
    void illegal_or_missing_host_is_not_saved() {
        store.save("age", " ", "a=1", "ua");
        store.save("age", "https://www.age.com/x", "a=1", "ua");

        assertEquals("", store.cookieHeader("age", "www.age.com"));
    }

    @Test
    void session_suffix_differs_between_anonymous_and_saved_cookie() {
        assertEquals(":anon", store.sessionSuffix("age"));

        store.save("age", "www.age.com", "a=1", "ua");
        String suffix = store.sessionSuffix("age");

        assertTrue(suffix.startsWith(":c"));
        assertNotEquals(":anon", suffix);
    }
}
