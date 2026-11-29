package com.Hamalog.security.annotation;

import io.swagger.v3.oas.annotations.Hidden;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 컨트롤러 인자({@code String})에 이 요청을 보낸 로그인 세션 ID 를 넣는다 — access token 의 sid 클레임
 * ("이 기기" 세션을 남기거나 맨 위에 보일 때). 세션 도입 전 토큰이면 null. 인증 주체가 없으면 401 UNAUTHORIZED.
 * OpenAPI 에는 나타나지 않는다 ({@link Hidden}).
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Hidden
public @interface CurrentSessionId {
}
