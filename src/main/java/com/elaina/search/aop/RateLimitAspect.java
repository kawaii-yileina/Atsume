package com.elaina.search.aop;

import jakarta.servlet.http.HttpServletRequest;

import com.elaina.search.annotation.RateLimit;
import com.elaina.search.manager.RateLimiterManager;
import com.elaina.search.utils.http.NetUtils;

import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 按客户端 IP 执行接口限流，动作、速率和动态后缀统一由注解声明。
 *
 * @author elaina
 */
@Aspect
@Component
@RequiredArgsConstructor
public class RateLimitAspect {

    private static final String UNKNOWN = "unknown";

    private static final SpelExpressionParser EXPRESSION_PARSER = new SpelExpressionParser();

    private static final DefaultParameterNameDiscoverer PARAMETER_DISCOVERER =
            new DefaultParameterNameDiscoverer();

    private final RateLimiterManager rateLimiterManager;

    @Around("@annotation(rateLimit)")
    public Object around(ProceedingJoinPoint joinPoint, RateLimit rateLimit) throws Throwable {
        String action = resolveAction(joinPoint, rateLimit);
        rateLimiterManager.checkRate(clientIp(), action, rateLimit.perSecond());
        return joinPoint.proceed();
    }

    private String resolveAction(ProceedingJoinPoint joinPoint, RateLimit rateLimit) {
        String suffix = rateLimit.actionSuffix();
        if (suffix == null || suffix.isBlank()) {
            return rateLimit.action();
        }
        MethodBasedEvaluationContext context = new MethodBasedEvaluationContext(
                joinPoint.getTarget(), ((org.aspectj.lang.reflect.MethodSignature)
                        joinPoint.getSignature()).getMethod(), joinPoint.getArgs(),
                PARAMETER_DISCOVERER);
        Object value = EXPRESSION_PARSER.parseExpression(suffix).getValue(context);
        return value == null ? rateLimit.action() : rateLimit.action() + ":" + value;
    }

    private String clientIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest request = attributes.getRequest();
            return NetUtils.getClientIp(request);
        }
        return UNKNOWN;
    }
}
