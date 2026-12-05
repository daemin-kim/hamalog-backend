package com.Hamalog.security;

import com.Hamalog.dto.auth.request.TokenRefreshRequest;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.dto.auth.response.TokenRefreshResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.validation.InvalidInputException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Validator;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 웹 앱의 refresh token 을 HttpOnly 쿠키로 주고받는다.
 *
 * <p>웹 앱(https://hamalog.shop, Expo web)은 예전에 refresh token 을 localStorage 에 두어 XSS 한 번이면 7일짜리 토큰이 새어 나갔다.
 * 이제 {@code X-Client: hamalog-app/{버전} (Web)} 요청에는
 * <ul>
 *   <li>로그인·소셜 토큰 로그인·계정 복구·갱신 응답: {@code Set-Cookie: hamalog_refresh=…; Path=/auth; Max-Age=<refresh 수명>;
 *       Secure; HttpOnly; SameSite=Strict} 를 주고, 본문 {@code refresh_token} 은 {@code null} (키는 남긴다)</li>
 *   <li>갱신·refresh token 로그아웃: 본문에 토큰이 없으면 쿠키에서 읽는다</li>
 *   <li>세션을 끝내는 응답(로그아웃·탈퇴·이 기기 세션 종료): 쿠키를 지운다 ({@code Max-Age=0}, 같은 Path·속성)</li>
 * </ul>
 * 네이티브 앱(iOS·Android)과 그 밖의 클라이언트는 그대로다 (본문 토큰, 쿠키 없음).
 *
 * <p><b>쿠키로 온 요청의 교차 사이트 요청(CSRF) 차단</b> — 쿠키는 브라우저가 자동으로 붙이므로 본문 토큰과 달리 막아야 한다.
 * <ol>
 *   <li>{@code SameSite=Strict}: hamalog.shop 과 api.hamalog.shop 은 같은 사이트라 보내지고, 다른 사이트에서 시작한 요청에는 붙지 않는다.</li>
 *   <li>웹 앱 {@code X-Client} 헤더 필수: 단순 요청(simple request)이 아니게 되어 브라우저가 CORS preflight 를 먼저 보내고,
 *       허용 출처({@code hamalog.cors.allowed-origins}) 밖이면 본 요청을 보내지 않는다.</li>
 *   <li>{@code Origin} 이 있으면 허용 출처여야 한다 (CORS 필터와 별도로 한 번 더).</li>
 * </ol>
 * 어긋나면 {@code 403 REFRESH_COOKIE_REJECTED}. 본문으로 온 토큰은 그 값 자체가 자격 증명이라 검사하지 않는다 (예전과 같음).
 *
 * <p>{@code hamalog.security.refresh-cookie.secure=false} 는 http://localhost 개발용이다 (Safari 는 http://localhost 에서
 * {@code Secure} 쿠키를 받지 않는다 — WebKit bug 218980). local·test 프로필 밖에서 false 면 기동을 멈춘다.
 */
@Component
public class RefreshTokenCookies {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenCookies.class);

    public static final String COOKIE_NAME = "hamalog_refresh";
    /** 갱신·로그아웃 API 가 모두 /auth 아래다 (다른 API 요청에는 붙지 않게) */
    public static final String COOKIE_PATH = "/auth";
    private static final String SAME_SITE = "Strict";
    private static final int MAX_LOGGED_HEADER_LENGTH = 100;

    private final AllowedOrigins allowedOrigins;
    private final Duration maxAge;
    private final boolean secure;
    private final Validator validator;

    public RefreshTokenCookies(
            @Value("${hamalog.cors.allowed-origins:" + AllowedOrigins.DEFAULT_ORIGIN + "}") String allowedOriginsCsv,
            @Value("${jwt.refresh-token.expiry:604800000}") long refreshTokenExpiryMs,
            @Value("${hamalog.security.refresh-cookie.secure:true}") boolean secure,
            Environment environment,
            Validator validator) {
        if (!secure && !KnownDevelopmentKeys.isDevelopmentProfile(environment)) {
            throw new IllegalStateException(String.format(
                    "⛔ hamalog.security.refresh-cookie.secure=false 는 local·test 프로필에서만 쓸 수 있습니다 (활성 프로필: %s). "
                            + "운영의 refresh 쿠키는 반드시 Secure 입니다.", Arrays.toString(environment.getActiveProfiles())));
        }
        this.allowedOrigins = AllowedOrigins.parse(allowedOriginsCsv);
        this.maxAge = Duration.ofSeconds(refreshTokenExpiryMs / 1000);
        this.secure = secure;
        this.validator = validator;
    }

    /** 웹 앱 요청인지 (refresh token 을 본문 대신 쿠키로 주고받는지) */
    public boolean isWebClient(HttpServletRequest request) {
        return LoginClient.isWebApp(request);
    }

    /**
     * 로그인 응답 ({@code /auth/login}·{@code /oauth2/kakao/token}·{@code /oauth2/apple/token}·{@code /auth/account/restore}).
     * 웹이면 refresh token 을 쿠키로 옮기고 본문은 null.
     */
    public ResponseEntity<LoginResponse> loginResponse(HttpServletRequest request, LoginResponse body) {
        if (!isWebClient(request) || body.refreshToken() == null) {
            return ResponseEntity.ok(body);
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, issue(body.refreshToken()).toString())
                .body(body.withoutRefreshToken());
    }

    /**
     * 갱신 응답. 웹이면 새 refresh token 을 쿠키로 (재사용 유예 안의 재요청에 같은 새 토큰을 다시 줄 때도 다시 심는다 —
     * 탭 두 개가 같은 쿠키로 동시에 갱신해도 둘 다 같은 새 쿠키를 받는다).
     */
    public ResponseEntity<TokenRefreshResponse> refreshResponse(HttpServletRequest request, TokenRefreshResponse body) {
        if (!isWebClient(request) || body.refreshToken() == null) {
            return ResponseEntity.ok(body);
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, issue(body.refreshToken()).toString())
                .body(body.withoutRefreshToken());
    }

    /**
     * 세션을 끝낸 응답 (204). 웹 앱이거나 refresh 쿠키가 왔으면 쿠키를 지운다.
     */
    public ResponseEntity<Void> sessionEnded(HttpServletRequest request) {
        if (!isWebClient(request) && readCookie(request).isEmpty()) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, expired().toString()).build();
    }

    /**
     * 갱신({@code POST /auth/refresh})에 쓸 refresh token: 본문 → 쿠키 순.
     *
     * @throws CustomException 403 REFRESH_COOKIE_REJECTED (쿠키로 왔는데 교차 사이트 검사 실패),
     *                         401 REFRESH_TOKEN_MISSING (웹 앱인데 본문·쿠키 모두 없음)
     * @throws InvalidInputException 400 INVALID_INPUT + violations.refreshToken (웹 앱이 아닌데 본문 토큰 없음 — 예전과 같다)
     */
    public String requireForRefresh(HttpServletRequest request, TokenRefreshRequest body) {
        return resolve(request, body).orElseThrow(() -> isWebClient(request)
                ? new CustomException(ErrorCode.REFRESH_TOKEN_MISSING)
                : missingBodyToken(body));
    }

    /**
     * refresh token 로그아웃({@code POST /auth/logout/refresh-token})에 쓸 토큰: 본문 → 쿠키 순.
     * 웹 앱인데 둘 다 없으면 empty (이미 로그아웃된 상태 → 204 로 끝낸다).
     *
     * @throws CustomException 403 REFRESH_COOKIE_REJECTED (쿠키로 왔는데 교차 사이트 검사 실패)
     * @throws InvalidInputException 400 (웹 앱이 아닌데 본문 토큰 없음 — 예전과 같다)
     */
    public Optional<String> resolveForLogout(HttpServletRequest request, TokenRefreshRequest body) {
        Optional<String> token = resolve(request, body);
        if (token.isEmpty() && !isWebClient(request)) {
            throw missingBodyToken(body);
        }
        return token;
    }

    private Optional<String> resolve(HttpServletRequest request, TokenRefreshRequest body) {
        String bodyToken = body == null ? null : body.refreshToken();
        if (StringUtils.hasText(bodyToken)) {
            return Optional.of(bodyToken);
        }
        Optional<String> cookie = readCookie(request);
        if (cookie.isPresent()) {
            verifyCookieRequest(request);
        }
        return cookie;
    }

    /** 쿠키로 온 요청: 웹 앱 X-Client 필수(→ preflight), Origin 이 있으면 허용 출처 */
    private void verifyCookieRequest(HttpServletRequest request) {
        if (!isWebClient(request)) {
            log.warn("[SECURITY] refresh 쿠키 요청 거절 - 웹 앱 X-Client 없음 - path: {}, X-Client: {}",
                    request.getRequestURI(), forLog(request.getHeader(LoginClient.CLIENT_HEADER)));
            throw new CustomException(ErrorCode.REFRESH_COOKIE_REJECTED);
        }
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        if (origin != null && !allowedOrigins.contains(origin)) {
            log.warn("[SECURITY] refresh 쿠키 요청 거절 - 허용되지 않은 Origin - path: {}, origin: {}",
                    request.getRequestURI(), forLog(origin));
            throw new CustomException(ErrorCode.REFRESH_COOKIE_REJECTED);
        }
    }

    private Optional<String> readCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        return Arrays.stream(cookies)
                .filter(cookie -> COOKIE_NAME.equals(cookie.getName()) && StringUtils.hasText(cookie.getValue()))
                .map(Cookie::getValue)
                .findFirst();
    }

    /** 본문·쿠키 모두 없는 네이티브 요청: {@code @Valid} 실패와 같은 400 (violations.refreshToken) */
    private InvalidInputException missingBodyToken(TokenRefreshRequest body) {
        Map<String, String> violations = new LinkedHashMap<>();
        validator.validate(body == null ? new TokenRefreshRequest(null) : body)
                .forEach(violation -> violations.putIfAbsent(violation.getPropertyPath().toString(), violation.getMessage()));
        return new InvalidInputException(ErrorCode.INVALID_INPUT, violations);
    }

    ResponseCookie issue(String refreshToken) {
        return cookie(refreshToken, maxAge);
    }

    ResponseCookie expired() {
        return cookie("", Duration.ZERO);
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(COOKIE_NAME, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite(SAME_SITE)
                .path(COOKIE_PATH)
                .maxAge(maxAge)
                .build();
    }

    private static String forLog(String value) {
        if (value == null) {
            return "-";
        }
        String cleaned = value.replaceAll("[\\r\\n\\t]", "_");
        return cleaned.length() > MAX_LOGGED_HEADER_LENGTH ? cleaned.substring(0, MAX_LOGGED_HEADER_LENGTH) : cleaned;
    }
}
