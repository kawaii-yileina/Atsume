package com.elaina.search.aop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.util.Arrays;

import com.elaina.search.annotation.RateLimit;
import com.elaina.search.manager.RateLimiterManager;
import com.elaina.search.model.dto.search.SearchRequest;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class RateLimitAspectTest {

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void uses_client_ip_and_static_action() throws Throwable {
        RateLimiterManager manager = mock(RateLimiterManager.class);
        RateLimitAspect aspect = new RateLimitAspect(manager);
        setRequest("10.0.0.8");
        Method method = method("staticTarget");
        ProceedingJoinPoint point = point(method, new SearchRequest());

        Object result = aspect.around(point, method.getAnnotation(RateLimit.class));

        assertEquals("ok", result);
        verify(manager).checkRate("10.0.0.8", "static-action", 2.0);
    }

    @Test
    void appends_dynamic_action_suffix() throws Throwable {
        RateLimiterManager manager = mock(RateLimiterManager.class);
        RateLimitAspect aspect = new RateLimitAspect(manager);
        setRequest("10.0.0.9");
        Method method = method("suffixTarget");
        SearchRequest request = new SearchRequest();
        request.setType("web");
        ProceedingJoinPoint point = point(method, request);

        aspect.around(point, method.getAnnotation(RateLimit.class));

        verify(manager).checkRate("10.0.0.9", "type-search:web", 1.0);
    }

    @RateLimit(action = "static-action", perSecond = 2.0)
    private Object staticTarget(SearchRequest request) {
        return "ok";
    }

    @RateLimit(action = "type-search", actionSuffix = "#p0.type")
    private Object suffixTarget(SearchRequest request) {
        return "ok";
    }

    private void setRequest(String ip) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(ip);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private Method method(String name) {
        return Arrays.stream(getClass().getDeclaredMethods())
                .filter(method -> method.getName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private ProceedingJoinPoint point(Method method, Object argument) throws Throwable {
        MethodSignature signature = mock(MethodSignature.class);
        when(signature.getMethod()).thenReturn(method);
        ProceedingJoinPoint point = mock(ProceedingJoinPoint.class);
        when(point.getSignature()).thenReturn(signature);
        when(point.getTarget()).thenReturn(this);
        when(point.getArgs()).thenReturn(new Object[]{argument});
        when(point.proceed()).thenReturn("ok");
        return point;
    }
}
