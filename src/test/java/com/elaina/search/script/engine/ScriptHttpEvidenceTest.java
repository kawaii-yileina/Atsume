package com.elaina.search.script.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 脚本 HTTP 证据测试：状态、主机、正常响应和网络失败。
 *
 * @author elaina
 */
class ScriptHttpEvidenceTest {

    @Test
    @DisplayName("记录状态码和主机")
    void should_record_status_and_host() {
        ScriptHttpEvidence evidence = new ScriptHttpEvidence();
        evidence.record("example.com", 503, "busy", "text/html");

        assertTrue(evidence.hasStatus(503));
        assertFalse(evidence.hasSuccessStatus());
        assertEquals(1, evidence.requestCount());
        assertEquals("example.com", evidence.statusesByHost().get(0).host());
    }

    @Test
    @DisplayName("记录请求路径，供路径级熔断使用")
    void should_record_request_path() {
        ScriptHttpEvidence evidence = new ScriptHttpEvidence();
        evidence.record("example.com", "/wp-json/wp/v2/posts", 503, "busy", "application/json");

        assertEquals("/wp-json/wp/v2/posts", evidence.statusesByRequest().get(0).path());
    }

    @Test
    @DisplayName("记录请求查询串，供 /?s= 这类搜索入口熔断使用")
    void should_record_request_query() {
        ScriptHttpEvidence evidence = new ScriptHttpEvidence();
        evidence.record("example.com", "/", "s=keyword", 503, "busy", "text/html");

        ScriptHttpEvidence.RequestStatus status = evidence.statusesByRequest().get(0);
        assertEquals("/", status.path());
        assertEquals("s=keyword", status.query());
    }

    @Test
    @DisplayName("2xx 文本响应且有内容时视为正常页面")
    void should_recognize_normal_page() {
        ScriptHttpEvidence evidence = new ScriptHttpEvidence();
        evidence.record("example.com", 200, "<html>ok</html>", "text/html");

        assertTrue(evidence.hasSuccessStatus());
        assertTrue(evidence.looksLikeNormalResponse());
    }

    @Test
    @DisplayName("网络失败时不再视为正常页面")
    void should_mark_network_failure() {
        ScriptHttpEvidence evidence = new ScriptHttpEvidence();
        evidence.record("example.com", 200, "<html>ok</html>", "text/html");
        evidence.recordNetworkFailure();

        assertEquals(1, evidence.networkFailureCount());
        assertFalse(evidence.looksLikeNormalResponse());
    }
}
