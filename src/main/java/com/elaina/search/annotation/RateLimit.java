package com.elaina.search.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 接口限流注解，由 RateLimitAspect 统一处理，避免控制器重复调用限流逻辑。
 *
 * @author elaina
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {

    /**
     * 限流动作标识，不同动作使用独立令牌桶。
     */
    String action();

    /**
     * 每秒补充的令牌数，默认 1 QPS。
     */
    double perSecond() default 1.0;

    /**
     * 可选的动态后缀表达式，例如 #p0.type；为空时只使用 action。
     */
    String actionSuffix() default "";
}
