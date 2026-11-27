package com.elaina.search.script;
import com.elaina.search.script.engine.ScriptEgressGuard;

import com.elaina.search.config.script.ScriptProperties;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 脚本出网护栏测试（A4.1 §9.3 L2）：每主机限速 + 响应缓存（不发真实 HTTP）
 *
 * @author elaina
 */
class ScriptEgressGuardTest {

    @Test
    @DisplayName("每主机限速：同主机连续请求第二次拿不到令牌，不同主机互不影响")
    void should_rate_limit_per_host() {
        ScriptProperties properties = new ScriptProperties();
        properties.setEgressMaxPerHostPerSecond(1.0);
        ScriptEgressGuard guard = new ScriptEgressGuard(properties);
        assertTrue(guard.tryAcquire("example.com"));
        assertFalse(guard.tryAcquire("example.com"));
        assertTrue(guard.tryAcquire("other.com"));
    }

    @Test
    @DisplayName("限速关闭时始终放行")
    void should_allow_when_rate_limit_disabled() {
        ScriptProperties properties = new ScriptProperties();
        properties.setEgressMaxPerHostPerSecond(0);
        ScriptEgressGuard guard = new ScriptEgressGuard(properties);
        for (int i = 0; i < 50; i++) {
            assertTrue(guard.tryAcquire("example.com"));
        }
    }

    @Test
    @DisplayName("响应缓存：写入后可命中")
    void should_cache_response() {
        ScriptEgressGuard guard = new ScriptEgressGuard(new ScriptProperties());
        assertNull(guard.getCached("k"));
        guard.cache("k", 200, "body");
        assertEquals(200, guard.getCached("k").status());
        assertEquals("body", guard.getCached("k").body());
    }

    @Test
    @DisplayName("缓存 TTL=0 时不缓存")
    void should_not_cache_when_disabled() {
        ScriptProperties properties = new ScriptProperties();
        properties.setEgressCacheTtlSeconds(0);
        ScriptEgressGuard guard = new ScriptEgressGuard(properties);
        guard.cache("k", 200, "body");
        assertNull(guard.getCached("k"));
    }

    @Test
    @DisplayName("响应体超过单条上限时不缓存")
    void should_not_cache_oversized_body() {
        ScriptEgressGuard guard = new ScriptEgressGuard(new ScriptProperties());
        String oversized = "a".repeat(512 * 1024 + 1);
        guard.cache("big", 200, oversized);
        assertNull(guard.getCached("big"));
    }
}
