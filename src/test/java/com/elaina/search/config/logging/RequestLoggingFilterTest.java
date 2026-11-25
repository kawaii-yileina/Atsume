package com.elaina.search.config.logging;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 请求链路日志：requestId 必须能贯穿 MDC、响应头，并在请求结束后清理。
 */
class RequestLoggingFilterTest {

    private final RequestLoggingFilter filter = new RequestLoggingFilter();

    @Test
    void 生成_requestId_并写入响应头与_MDC() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/user/current");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> mdcDuringRequest = new AtomicReference<>();

        filter.doFilter(request, response, (servletRequest, servletResponse) ->
                mdcDuringRequest.set(MDC.get(RequestLoggingFilter.REQUEST_ID_MDC_KEY)));

        String requestId = response.getHeader(RequestLoggingFilter.REQUEST_ID_HEADER);
        assertThat(requestId).isNotBlank();
        assertThat(mdcDuringRequest.get()).isEqualTo(requestId);
        assertThat(MDC.get(RequestLoggingFilter.REQUEST_ID_MDC_KEY)).isNull();
    }

    @Test
    void 复用调用方传入的合法_requestId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/script/dev");
        request.addHeader(RequestLoggingFilter.REQUEST_ID_HEADER, "client-123");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (servletRequest, servletResponse) -> {
        });

        assertThat(response.getHeader(RequestLoggingFilter.REQUEST_ID_HEADER)).isEqualTo("client-123");
    }

    @Test
    void 过长的_requestId_不被信任() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/discover/anime");
        request.addHeader(RequestLoggingFilter.REQUEST_ID_HEADER, "x".repeat(128));
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (servletRequest, servletResponse) -> {
        });

        String requestId = response.getHeader(RequestLoggingFilter.REQUEST_ID_HEADER);
        assertThat(requestId).isNotBlank();
        assertThat(requestId).isNotEqualTo("x".repeat(128));
    }
}
