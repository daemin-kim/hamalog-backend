package com.Hamalog.dto.auth.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * refresh token 요청 본문 ({@code POST /auth/refresh}, {@code POST /auth/logout/refresh-token}).
 *
 * <p>네이티브 앱은 본문에 refresh token 을 보낸다. 웹 앱은 본문 없이(또는 {@code {}}) 보내고 서버가 HttpOnly 쿠키
 * {@code hamalog_refresh} 에서 읽는다 ({@link com.Hamalog.security.RefreshTokenCookies}). 그래서 컨트롤러는 이 본문에
 * {@code @Valid} 를 걸지 않고, 본문·쿠키 모두 없을 때만 이 검증 규칙으로 예전과 같은 400 을 만든다.
 */
@Schema(description = "토큰 갱신 요청 데이터")
public record TokenRefreshRequest(
    @NotBlank(message = "{auth.refreshToken.notBlank}")
    @Schema(description = "리프레시 토큰. 웹 앱은 생략 (HttpOnly 쿠키 hamalog_refresh 로 보낸다)")
    String refreshToken
) {}
