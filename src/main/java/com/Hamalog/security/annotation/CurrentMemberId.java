package com.Hamalog.security.annotation;

import io.swagger.v3.oas.annotations.Hidden;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 컨트롤러 인자({@code Long})에 로그인한 회원 ID 를 넣는다 — JWT 인증 주체({@link com.Hamalog.security.CustomUserDetails})의 memberId.
 *
 * <p>"누구의 데이터인가" 는 이 값이 정한다. 회원 ID 를 경로·쿼리·본문으로 받지 않는다 (옛 경로 별칭만 예외 — 소유권 검사 유지).
 * 인증 주체가 없으면 401 UNAUTHORIZED ({@link com.Hamalog.security.CurrentPrincipalArgumentResolver}).
 * OpenAPI 에는 나타나지 않는다 ({@link Hidden}).
 *
 * <pre>{@code
 * @GetMapping
 * public ResponseEntity<MoodDiaryListResponse> getMyMoodDiaries(@CurrentMemberId Long memberId, ...) { ... }
 * }</pre>
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Hidden
public @interface CurrentMemberId {
}
