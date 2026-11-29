package com.Hamalog.security.jwt;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.util.StringUtils;

/**
 * {@code Authorization: Bearer <token>} 헤더 읽기 — 필터·컨트롤러가 각자 {@code substring(7)} 하던 것을 한 곳에 모았다.
 * 토큰이 유효한지는 보지 않는다 ({@link JwtTokenProvider#validateToken}).
 */
public final class BearerTokens {

    public static final String PREFIX = "Bearer ";

    private BearerTokens() {
    }

    /** 요청의 Bearer 토큰 (헤더가 없거나 Bearer 형식이 아니거나 토큰이 비었으면 empty) */
    public static Optional<String> resolve(HttpServletRequest request) {
        return parse(request.getHeader(HttpHeaders.AUTHORIZATION));
    }

    /** Authorization 헤더 값에서 Bearer 토큰을 꺼낸다 (없거나 비었으면 empty) */
    public static Optional<String> parse(String authorizationHeader) {
        if (!hasBearerScheme(authorizationHeader)) {
            return Optional.empty();
        }
        String token = authorizationHeader.substring(PREFIX.length());
        return token.isEmpty() ? Optional.empty() : Optional.of(token);
    }

    /** Bearer 형식의 Authorization 헤더가 왔는지 (토큰이 비었어도 true — 401 코드를 INVALID_TOKEN 으로 고를 때 등) */
    public static boolean hasBearerScheme(HttpServletRequest request) {
        return hasBearerScheme(request.getHeader(HttpHeaders.AUTHORIZATION));
    }

    private static boolean hasBearerScheme(String authorizationHeader) {
        return StringUtils.hasText(authorizationHeader) && authorizationHeader.startsWith(PREFIX);
    }
}
