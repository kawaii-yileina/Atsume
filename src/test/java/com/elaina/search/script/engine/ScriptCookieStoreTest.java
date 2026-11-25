package com.elaina.search.script.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * 人工验证 Cookie 本地缓存测试：读写、覆盖和脚本隔离。
 */
class ScriptCookieStoreTest {

    private final ScriptCookieStore store = new ScriptCookieStore();

    @Test
    void saves_and_reads_cookie_state() {
        store.save("age", "a=1", "ua");
        assertEquals("a=1", store.cookieHeader("age"));
        assertEquals("ua", store.userAgent("age"));
    }

    @Test
    void latest_cookie_replaces_previous_state() {
        store.save("age", "a=1", "ua-1");
        store.save("age", "a=2", "ua-2");
        assertEquals("a=2", store.cookieHeader("age"));
        assertEquals("ua-2", store.userAgent("age"));
    }

    @Test
    void different_sources_do_not_share_cookie() {
        store.save("age", "a=7", "ua-7");
        store.save("pixiv", "a=8", "ua-8");
        assertEquals("a=7", store.cookieHeader("age"));
        assertEquals("a=8", store.cookieHeader("pixiv"));
    }
}
