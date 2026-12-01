package com.elaina.search.script.doctor;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import com.elaina.search.script.doctor.probe.SourceReachabilityProbe;
import com.elaina.search.script.fetch.FetchResult;
import com.elaina.search.script.fetch.FetchStatusException;
import com.elaina.search.script.fetch.FetchStrategy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 站点根页面可达性探测测试。
 *
 * @author elaina
 */
class SourceReachabilityProbeTest {

    @Test
    @DisplayName("根页面 200 视为可达")
    void should_treat_ok_as_reachable() {
        SourceReachabilityProbe probe = new SourceReachabilityProbe(
                stub(url -> new FetchResult(200, "text/html", "<html>ok</html>", url)));

        assertTrue(probe.isReachable("example.com"));
    }

    @Test
    @DisplayName("根页面 503 视为不可达")
    void should_treat_server_error_as_unreachable() {
        SourceReachabilityProbe probe = new SourceReachabilityProbe(stub(url -> {
            throw new FetchStatusException(503);
        }));

        assertFalse(probe.isReachable("example.com"));
    }

    @Test
    @DisplayName("网络异常视为不可达")
    void should_treat_network_failure_as_unreachable() {
        SourceReachabilityProbe probe = new SourceReachabilityProbe(stub(url -> {
            throw new IllegalStateException("connection reset");
        }));

        assertFalse(probe.isReachable("example.com"));
    }

    @Test
    @DisplayName("主机为空时不发起探测")
    void should_skip_blank_host() {
        SourceReachabilityProbe probe = new SourceReachabilityProbe(stub(url -> {
            throw new AssertionError("不应发起请求");
        }));

        assertFalse(probe.isReachable(" "));
    }

    private FetchStrategy stub(FetchCall call) {
        return new FetchStrategy() {
            @Override
            public String name() {
                return "stub";
            }

            @Override
            public boolean supports(String url) {
                return true;
            }

            @Override
            public FetchResult fetch(String url, Map<String, String> headers) {
                return call.fetch(url);
            }

            @Override
            public FetchResult post(String url, String body, Map<String, String> headers) {
                throw new UnsupportedOperationException();
            }
        };
    }

    @FunctionalInterface
    private interface FetchCall {
        FetchResult fetch(String url);
    }
}
