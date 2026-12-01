package com.elaina.search.utils.http;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 熔断测试：路径级熔断、根路径升级、主机共域和暂停文案。
 *
 * @author elaina
 */
class HostCircuitBreakerTest {

    @Test
    @DisplayName("非根路径 503 只熔断该路径，不影响同站点其他页面")
    void should_block_only_failed_path_on_endpoint_throttle() {
        HostCircuitBreaker breaker = new HostCircuitBreaker();

        breaker.recordStatus("https://www.example.com/wp-json/wp/v2/posts", 503);

        assertTrue(breaker.isBlocked("https://www.example.com/wp-json/"));
        assertFalse(breaker.isBlocked("https://www.example.com/tag/demo/"));
        assertFalse(breaker.isHostBlocked("example.com"));
    }

    @Test
    @DisplayName("根路径 503 升级为域名级熔断，子域一起停手")
    void should_block_registered_domain_on_root_throttle() {
        HostCircuitBreaker breaker = new HostCircuitBreaker();

        breaker.recordStatus("https://www.example.com/", 503);

        assertTrue(breaker.isHostBlocked("example.com"));
        assertTrue(breaker.isBlocked("https://api.example.com/b"));
        assertFalse(breaker.isBlocked("other.com"));
    }

    @Test
    @DisplayName("根路径带查询串的 503 只熔断该查询入口，不升级为整站熔断")
    void should_block_query_scope_on_root_query_throttle() {
        HostCircuitBreaker breaker = new HostCircuitBreaker();

        breaker.recordStatus("https://example.com/?s=%E5%86%99%E7%9C%9F", 503);

        assertFalse(breaker.isHostBlocked("example.com"));
        assertTrue(breaker.isBlocked("https://example.com/?s=other"));
        assertFalse(breaker.isBlocked("https://example.com/category/demo/"));
    }

    @Test
    @DisplayName("非 429/503 不触发熔断")
    void should_ignore_other_status() {
        HostCircuitBreaker breaker = new HostCircuitBreaker();

        breaker.recordStatus("example.com", 500);
        breaker.recordStatus("example.com", 200);

        assertFalse(breaker.isBlocked("example.com"));
    }

    @Test
    @DisplayName("localhost 和单标签内网主机不会因公共后缀解析失败而抛异常")
    void should_not_fail_for_single_label_host() {
        HostCircuitBreaker breaker = new HostCircuitBreaker();

        breaker.recordStatus("http://localhost:8080/", 503);
        breaker.recordStatus("http://wiki/", 429);

        assertTrue(breaker.isBlocked("http://localhost:8080/"));
        assertTrue(breaker.isBlocked("http://wiki/"));
        assertFalse(breaker.isBlocked("http://other-internal/"));
    }

    @Test
    @DisplayName("暂停文案使用配置的时长")
    void should_describe_configured_ttl() {
        HostCircuitBreaker breaker = new HostCircuitBreaker(Duration.ofSeconds(30), 8);
        breaker.recordStatus("example.com", 429);

        String message = breaker.blockedMessage("example.com");

        assertTrue(message.contains("30 秒"));
        assertFalse(message.contains("2 分钟"));
    }

    @Test
    @DisplayName("路径级熔断文案说明具体接口")
    void should_describe_path_scope() {
        HostCircuitBreaker breaker = new HostCircuitBreaker();
        breaker.recordStatus("https://example.com/wp-json/posts", 429);

        String message = breaker.blockedMessage("https://example.com/wp-json/posts");

        assertTrue(message.contains("/wp-json"));
    }
}
