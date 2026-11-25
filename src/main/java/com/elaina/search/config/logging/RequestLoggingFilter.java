package com.elaina.search.config.logging;

import java.io.IOException;
import java.util.UUID;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 请求日志过滤器：为每个请求分配 requestId，并记录耗时与状态码。
 *
 * 为什么需要：
 * 桌面端出问题时，用户只能提供一段日志或截图。没有 requestId 时，
 * 同一次搜索/播放解析产生的多行日志无法串起来，排查成本很高。
 *
 * 约束：
 * - 只记录方法、路径、状态码和耗时，不记录请求体和查询串，避免 Cookie、Token 落盘；
 * - 5xx 记 ERROR，4xx 记 WARN，成功请求只记 DEBUG，避免日常日志膨胀。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLoggingFilter extends OncePerRequestFilter {

    public static final String REQUEST_ID_HEADER = "X-Request-Id";

    public static final String REQUEST_ID_MDC_KEY = "requestId";

    private static final int MAX_REQUEST_ID_LENGTH = 64;

    private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String requestId = resolveRequestId(request.getHeader(REQUEST_ID_HEADER));
        MDC.put(REQUEST_ID_MDC_KEY, requestId);
        response.setHeader(REQUEST_ID_HEADER, requestId);

        long startedAt = System.currentTimeMillis();
        try {
            filterChain.doFilter(request, response);
        } finally {
            long costMillis = System.currentTimeMillis() - startedAt;
            int status = response.getStatus();
            if (status >= 500) {
                log.error("{} {} -> {} ({}ms)", request.getMethod(), request.getRequestURI(), status, costMillis);
            } else if (status >= 400) {
                log.warn("{} {} -> {} ({}ms)", request.getMethod(), request.getRequestURI(), status, costMillis);
            } else {
                log.debug("{} {} -> {} ({}ms)", request.getMethod(), request.getRequestURI(), status, costMillis);
            }
            MDC.remove(REQUEST_ID_MDC_KEY);
        }
    }

    /**
     * 优先复用调用方传入的 requestId，方便客户端把前后端日志对上；
     * 非法或过长的值不信任，统一换成短 UUID。
     */
    private String resolveRequestId(String incoming) {
        if (incoming != null && !incoming.isBlank() && incoming.length() <= MAX_REQUEST_ID_LENGTH) {
            return incoming;
        }
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
