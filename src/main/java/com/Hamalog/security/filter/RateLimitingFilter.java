package com.Hamalog.security.filter;

import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.RequestPaths;
import com.Hamalog.security.SecurityErrorResponseWriter;
import com.Hamalog.security.jwt.BearerTokens;
import com.Hamalog.security.jwt.JwtTokenProvider;
import com.Hamalog.service.security.RateLimitingService;
import com.Hamalog.service.security.RateLimitingService.ApiCategory;
import com.Hamalog.service.security.RateLimitingService.Decision;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 인증 API · 인증이 필요한 모든 API 레이트 리밋.
 *
 * <ul>
 *   <li>경로는 디스패처와 같은 디코딩·정규화 경로({@link RequestPaths})로 비교한다. 예전에는 원문 URI 로 비교해
 *       {@code /auth/%6Cogin} 이 인증 레이트 리밋을 빠져나가면서 로그인 핸들러로 갔다.
 *       인코딩된 구분자 등 뜻이 모호한 경로는 여기서 400 INVALID_REQUEST_PATH 로 끝낸다.</li>
 *   <li>키: 인증 API 는 IP + 본문의 loginId (+ IP 전체), 그 밖의 API 는 access token 의 회원 ID
 *       (서명이 맞는 토큰이 없으면 IP). 통신사 CGNAT 처럼 여러 사용자가 한 IP 를 쓸 때 서로의 한도를 쓰지 않는다.</li>
 *   <li>인증 없이 부르는 경로({@link #UNLIMITED_PREFIXES}: 토큰 갱신·문서·헬스체크)는 세지 않는다.
 *       나머지(인증이 필요한 모든 경로, {@code /member/**} 포함)는 회원 기본 버킷을 쓰고, 건강 기록 쓰기와 무거운 조회
 *       ({@code /export/**}·{@code /report}·{@code /medication-stats/**}·{@code /home/calendar})는 더 좁은 버킷도 함께 쓴다.
 *       예전에는 건강 기록 4개 경로만 셌다.</li>
 *   <li>초과하면 429 TOO_MANY_REQUESTS + Retry-After(초).</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "spring.data.redis.host")
public class RateLimitingFilter extends OncePerRequestFilter {

    /** 로그인 ID 를 읽으려고 미리 볼 본문 크기 (로그인·가입 JSON 은 1KB 안쪽) */
    private static final int MAX_PEEK_BYTES = 16 * 1024;
    /**
     * 컨트롤러(spring.jackson.use-jackson2-defaults)와 같이 JSON 값 뒤의 내용을 무시한다. Jackson 3 기본값(실패)이면
     * 컨트롤러는 읽는 본문에서 이 필터만 loginId 를 못 읽는다.
     */
    private static final JsonMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    private final RateLimitingService rateLimitingService;
    private final TrustedProxyService trustedProxyService;
    private final JwtTokenProvider jwtTokenProvider;

    private static final Set<String> AUTH_ENDPOINTS = Set.of(
        "/auth/login",
        "/auth/signup",
        "/auth/check-email",
        "/auth/logout",
        "/auth/logout/refresh-token",
        "/auth/account/restore",
        "/oauth2/google/token"
    );

    /**
     * loginId 를 읽지 못한 로그인 계열 요청(16KB 넘는 본문·JSON 아님·필드 없음)이 함께 쓰는 loginId 자리 값.
     * IP 버킷만 쓰게 두면 본문을 부풀려 엄격한 IP + loginId 한도를 피할 수 있었다.
     */
    static final String UNREADABLE_LOGIN_ID = "-";

    /** 본문에 loginId 가 있는 인증 API (IP + loginId 버킷을 쓴다) */
    private static final Set<String> LOGIN_ID_ENDPOINTS = Set.of("/auth/login", "/auth/signup", "/auth/check-email");

    /** 건강 기록 쓰기 API (회원 기본 버킷 + {@code hamalog.rate-limit.api.*}) */
    private static final Set<String> RECORD_PREFIXES = Set.of(
        "/medication-record",
        "/medication-doses",
        "/medication-schedule",
        "/side-effect"
    );

    /** 무거운 조회 API (회원 기본 버킷 + {@code hamalog.rate-limit.heavy.*}) */
    private static final Set<String> HEAVY_PREFIXES = Set.of(
        "/export",
        "/report",
        "/medication-stats",
        "/home/calendar"
    );

    /**
     * 세지 않는 경로 (인증 없이 부르거나 운영 도구). 토큰 갱신은 refresh token(256비트) 자체가 비밀이라 IP 한도로 묶지 않는다
     * (공유 IP 의 많은 사용자가 같이 갱신한다). 그 밖의 경로는 모두 센다 — 예전 웹 OAuth2 흐름({@code /oauth2/**}·
     * {@code /login/oauth2/**})·Apple 서버 알림을 위해 비워 두던 자리는 그 흐름을 없애며 뺐다 (지금 /oauth2 아래는 인증 레이트 리밋을
     * 쓰는 {@code /oauth2/google/token} 뿐).
     */
    static final Set<String> UNLIMITED_PREFIXES = Set.of(
        "/auth/refresh",
        "/error",
        "/v3/api-docs",
        "/swagger-ui",
        "/swagger-ui.html",
        "/actuator"
    );

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        Optional<String> lookupPath = RequestPaths.lookupPath(request);
        if (lookupPath.isEmpty()) {
            log.warn("[SECURITY] 모호한 요청 경로 거절 - method: {}", request.getMethod());
            SecurityErrorResponseWriter.write(request, response, HttpStatus.BAD_REQUEST,
                    ErrorCode.INVALID_REQUEST_PATH.getCode(), ErrorCode.INVALID_REQUEST_PATH.getMessage());
            return;
        }
        String path = lookupPath.get();
        boolean isAuthEndpoint = AUTH_ENDPOINTS.contains(path);
        if (!isAuthEndpoint && matchesAny(UNLIMITED_PREFIXES, path)) {
            filterChain.doFilter(request, response);
            return;
        }

        String clientIp = trustedProxyService.resolveClientIp(request).orElse("unknown");
        HttpServletRequest forwarded = request;
        Decision decision;
        if (isAuthEndpoint) {
            String loginId = null;
            if (LOGIN_ID_ENDPOINTS.contains(path)) {
                // JSON 본문만 미리 읽는다 (폼 본문을 읽어 버리면 getParameter 가 비게 된다)
                if ("POST".equalsIgnoreCase(request.getMethod()) && isJson(request)) {
                    PeekableBodyRequest peekable = PeekableBodyRequest.wrap(request, MAX_PEEK_BYTES);
                    forwarded = peekable;
                    loginId = readLoginId(peekable);
                }
                if (loginId == null) {
                    loginId = UNREADABLE_LOGIN_ID;
                }
            }
            decision = rateLimitingService.consumeAuth(clientIp, loginId);
        } else {
            Long memberId = BearerTokens.resolve(request).flatMap(jwtTokenProvider::peekMemberId).orElse(null);
            decision = rateLimitingService.consumeApi(memberId, clientIp, categoryOf(path));
        }

        if (!decision.allowed()) {
            log.warn("Rate limit exceeded - URI: {}, auth endpoint: {}", path, isAuthEndpoint);
            response.setHeader("Retry-After", String.valueOf(decision.retryAfterSeconds()));
            // 다른 에러와 같은 표준 형식 {code, message, path, violations, timestamp, traceId}
            SecurityErrorResponseWriter.write(request, response, HttpStatus.TOO_MANY_REQUESTS,
                    "TOO_MANY_REQUESTS",
                    isAuthEndpoint
                            ? "인증 요청이 너무 많아요. 잠시 후 다시 시도해 주세요."
                            : "요청이 너무 많아요. 잠시 후 다시 시도해 주세요.");
            return;
        }

        addRateLimitHeaders(response, decision);
        filterChain.doFilter(forwarded, response);
    }

    /** 경로 종류 (건강 기록 쓰기 · 무거운 조회 · 그 밖) */
    static ApiCategory categoryOf(String path) {
        if (matchesAny(RECORD_PREFIXES, path)) {
            return ApiCategory.RECORD;
        }
        if (matchesAny(HEAVY_PREFIXES, path)) {
            return ApiCategory.HEAVY;
        }
        return ApiCategory.DEFAULT;
    }

    /** 경로가 접두어 중 하나와 같거나 그 아래인지 ({@code /report} 는 {@code /reports} 와 다르다) */
    private static boolean matchesAny(Set<String> prefixes, String path) {
        return prefixes.stream().anyMatch(prefix -> path.equals(prefix) || path.startsWith(prefix + "/"));
    }

    private static void addRateLimitHeaders(HttpServletResponse response, Decision decision) {
        response.setHeader("X-RateLimit-Limit-Minute", String.valueOf(decision.limitPerMinute()));
        response.setHeader("X-RateLimit-Limit-Hour", String.valueOf(decision.limitPerHour()));
        if (decision.remainingThisMinute() >= 0) {
            response.setHeader("X-RateLimit-Remaining", String.valueOf(decision.remainingThisMinute()));
        }
    }

    private static boolean isJson(HttpServletRequest request) {
        String contentType = request.getContentType();
        return contentType != null
                && contentType.toLowerCase(java.util.Locale.ROOT).contains(MediaType.APPLICATION_JSON_VALUE);
    }

    /** JSON 본문의 loginId (없거나 해석할 수 없으면 null → IP 버킷만) */
    private static String readLoginId(PeekableBodyRequest request) {
        byte[] body = request.completeBody();
        if (body == null || body.length == 0) {
            return null;
        }
        try {
            JsonNode loginId = JSON.readTree(body).get("loginId");
            return loginId != null && loginId.isString() && StringUtils.hasText(loginId.asString()) ? loginId.asString() : null;
        } catch (JacksonException e) {
            return null;
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // 정적 리소스·헬스체크만 건너뛴다. 모호한 경로는 건너뛰지 않고 doFilterInternal 에서 거절한다
        String path = RequestPaths.lookupPath(request).orElse(null);
        if (path == null) {
            return false;
        }
        return path.startsWith("/static/")
                || path.startsWith("/css/")
                || path.startsWith("/js/")
                || path.startsWith("/images/")
                || path.startsWith("/favicon.ico")
                || path.startsWith("/actuator/health");
    }
}
