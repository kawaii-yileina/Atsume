package com.elaina.search.script.fetch;

import java.util.List;

import com.elaina.search.config.search.FetchProperties;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.exception.BusinessException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HTTP 抓取策略测试：域名管控 + SSRF（均在校验阶段拒绝，不发起真实网络请求）
 *
 * @author elaina
 */
class HttpFetchStrategyTest {

    private HttpFetchStrategy strategy(boolean allowAnyDomain, List<String> hosts) {
        ScriptProperties scriptProperties = new ScriptProperties();
        scriptProperties.setAllowedHosts(hosts);
        FetchProperties fetchProperties = new FetchProperties();
        fetchProperties.setAllowAnyDomain(allowAnyDomain);
        return new HttpFetchStrategy(scriptProperties, fetchProperties);
    }

    @Test
    @DisplayName("supports：仅 http/https")
    void should_support_http_only() {
        HttpFetchStrategy strategy = strategy(false, List.of("example.com"));
        assertTrue(strategy.supports("https://example.com/x"));
        assertFalse(strategy.supports("ftp://example.com/x"));
        assertFalse(strategy.supports(""));
    }

    @Test
    @DisplayName("默认仅白名单域名，非白名单被拒")
    void should_reject_non_allowlisted_host() {
        HttpFetchStrategy strategy = strategy(false, List.of("example.com"));
        assertThrows(BusinessException.class, () -> strategy.fetch("https://evil.com/x", null));
    }

    @Test
    @DisplayName("全域开启后仍拦截内网地址（SSRF）")
    void should_block_private_host_even_when_any_domain() {
        HttpFetchStrategy strategy = strategy(true, List.of());
        assertThrows(BusinessException.class, () -> strategy.fetch("http://127.0.0.1/x", null));
    }
}
