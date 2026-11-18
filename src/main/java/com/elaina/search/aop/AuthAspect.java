package com.elaina.search.aop;

import java.lang.reflect.Method;

import com.elaina.search.annotation.AuthCheck;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.enums.UserRoleEnum;
import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.service.user.UserService;

import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 权限校验切面
 * 拦截规则：方法级 @AuthCheck 优先；方法未标注时回退读取控制器类级 @AuthCheck。
 * 未登录抛 40100，角色不匹配抛 40300。
 *
 * @author elaina
 */
@Aspect
@Component
@RequiredArgsConstructor
public class AuthAspect {

    private final UserService userService;

    /**
     * 类级或方法级标注了 @AuthCheck 的执行点全部进入本切面
     */
    @Around("@within(com.elaina.search.annotation.AuthCheck) || @annotation(com.elaina.search.annotation.AuthCheck)")
    public Object doInterceptor(ProceedingJoinPoint joinPoint) throws Throwable {
        ServletRequestAttributes attributes =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR);
        }
        HttpServletRequest request = attributes.getRequest();

        // 1. 获取登录态（未登录直接拒绝）
        LoginUserVO loginUserVO = userService.getLoginUserMustLogin(request);

        // 2. 解析生效的注解：方法级优先，类级兜底
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        AuthCheck authCheck = AnnotationUtils.findAnnotation(method, AuthCheck.class);
        if (authCheck == null) {
            authCheck = AnnotationUtils.findAnnotation(joinPoint.getTarget().getClass(), AuthCheck.class);
        }

        // 3. 角色校验：要求 admin 时实际角色必须匹配
        if (authCheck != null && authCheck.mustRole() != UserRoleEnum.USER) {
            UserRoleEnum actualRole = UserRoleEnum.getEnumByValue(loginUserVO.getUserRole());
            if (actualRole == null || actualRole != authCheck.mustRole()) {
                throw new BusinessException(ErrorCode.NO_AUTH_ERROR);
            }
        }
        return joinPoint.proceed();
    }
}
