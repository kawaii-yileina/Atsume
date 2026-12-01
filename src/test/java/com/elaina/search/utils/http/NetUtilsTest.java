package com.elaina.search.utils.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 脚本白名单通配规则：子域通配只应覆盖可注册域名，不能放开整个顶级域。
 *
 * @author elaina
 */
class NetUtilsTest {

    @Test
    @DisplayName("精确主机与子域通配都能命中")
    void should_match_exact_and_wildcard() {
        assertTrue(NetUtils.hostAllowed("example.com", List.of("example.com")));
        assertTrue(NetUtils.hostAllowed("cdn.example.com", List.of("*.example.com")));
        assertTrue(NetUtils.hostAllowed("a.b.example.com", List.of("*.example.com")));
        // 通配不匹配裸域，避免脚本把声明范围扩大到主站
        assertFalse(NetUtils.hostAllowed("example.com", List.of("*.example.com")));
        assertFalse(NetUtils.hostAllowed("evil-example.com", List.of("*.example.com")));
    }

    @Test
    @DisplayName("查询串保留参数名，敏感参数值脱敏")
    void should_mask_sensitive_query_values() {
        String masked = NetUtils.maskQuery("s=%E5%86%99%E7%9C%9F&token=abc123&page=2");

        assertTrue(masked.contains("s=%E5%86%99%E7%9C%9F"), masked);
        assertTrue(masked.contains("page=2"), masked);
        assertTrue(masked.contains("token=***"), masked);
        assertFalse(masked.contains("abc123"), masked);
        assertEquals("", NetUtils.maskQuery(""));
    }

    @Test
    @DisplayName("通配到顶级域或公共后缀的条目被忽略")
    void should_reject_public_suffix_wildcards() {
        assertFalse(NetUtils.hostAllowed("anything.com", List.of("*.com")));
        assertFalse(NetUtils.hostAllowed("a.example.co.uk", List.of("*.co.uk")));
        assertFalse(NetUtils.hostAllowed("a.example.com.cn", List.of("*.com.cn")));
        assertFalse(NetUtils.hostAllowed("a.example.com", List.of("*.")));
    }
}
