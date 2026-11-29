package com.Hamalog.security;

import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.annotation.CurrentMemberId;
import com.Hamalog.security.annotation.CurrentSessionId;
import org.springframework.core.MethodParameter;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * {@link CurrentMemberId} ({@code Long}) · {@link CurrentSessionId} ({@code String}) 인자를 인증 주체에서 채운다.
 *
 * <p>컨트롤러마다 복사해 두던 {@code getAuthenticatedMemberId(userDetails)} 와 {@code SecurityContextHolder} 직접 조회를
 * 대신한다. 인증 주체가 {@link CustomUserDetails} 가 아니면(미인증·익명) 401 UNAUTHORIZED — 보호된 경로는 보안 필터가
 * 먼저 401 을 주므로, 여기서 던지는 것은 설정이 어긋났을 때의 안전장치다.
 * 타입이 맞지 않게 붙이면(예: {@code @CurrentMemberId String}) 그 경로의 첫 요청에서 바로 드러나도록 IllegalStateException.
 */
public class CurrentPrincipalArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(CurrentMemberId.class)
                || parameter.hasParameterAnnotation(CurrentSessionId.class);
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        if (parameter.hasParameterAnnotation(CurrentMemberId.class)) {
            requireType(parameter, Long.class, CurrentMemberId.class);
            return currentPrincipal().getMemberId();
        }
        requireType(parameter, String.class, CurrentSessionId.class);
        return currentPrincipal().getSessionId();
    }

    private static CustomUserDetails currentPrincipal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof CustomUserDetails principal
                && principal.getMember() != null && principal.getMemberId() != null) {
            return principal;
        }
        throw new CustomException(ErrorCode.UNAUTHORIZED);
    }

    private static void requireType(MethodParameter parameter, Class<?> expected, Class<?> annotation) {
        if (!expected.equals(parameter.getParameterType())) {
            throw new IllegalStateException("@" + annotation.getSimpleName() + " 는 " + expected.getSimpleName()
                    + " 인자에만 붙일 수 있습니다: " + parameter.getExecutable());
        }
    }
}
