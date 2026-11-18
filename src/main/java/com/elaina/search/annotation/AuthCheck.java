package com.elaina.search.annotation;
import com.elaina.search.aop.AuthAspect;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import com.elaina.search.model.enums.UserRoleEnum;

/**
 * 权限校验注解：标注在需要鉴权的接口方法或控制器类上，由 AuthAspect 统一拦截
 * 类级标注对该控制器全部接口生效，方法级标注优先级更高。
 *
 * @author elaina
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface AuthCheck {

    /**
     * 必须具备的角色，缺省为登录即可
     */
    UserRoleEnum mustRole() default UserRoleEnum.USER;
}
