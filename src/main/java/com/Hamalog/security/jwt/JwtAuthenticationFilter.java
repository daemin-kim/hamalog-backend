package com.Hamalog.security.jwt;

import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.member.AccountDeletionScheduledException;
import com.Hamalog.logging.LoggingConstants;
import com.Hamalog.logging.MDCUtil;
import com.Hamalog.logging.SensitiveDataMasker;
import com.Hamalog.security.CustomUserDetails;
import com.Hamalog.security.RequestPaths;
import com.Hamalog.security.SecurityErrorResponseWriter;
import com.Hamalog.security.filter.TrustedProxyService;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Bearer access token 인증.
 *
 * <ul>
 *   <li>토큰이 무효(서명·만료·블랙리스트·종료된 세션·sid 없음·없는 회원)면 인증 없이 계속 → 보호된 API 는 엔트리 포인트가 401.</li>
 *   <li>subject(로그인 ID)로 찾은 회원의 ID 가 토큰의 {@code memberId} 클레임과 다르면(클레임 없음 포함) 역시 인증 없이 계속.
 *       예전에는 subject 만 보아, 탈퇴한 회원의 토큰이 같은 이메일로 다시 가입한 회원으로 인증될 수 있었다.</li>
 *   <li>탈퇴 유예 중인 회원이면 403 ACCOUNT_DELETION_SCHEDULED (로그인·복구 API 는 인증 없이 그대로 통과).</li>
 *   <li><b>DB·Redis 장애 등 인증과 무관한 오류는 503 SERVICE_UNAVAILABLE</b> 로 끝낸다. 예전에는 모든 예외를 삼켜
 *       인증 없이 계속했기 때문에 일시 장애가 401 이 되어 앱이 refresh 실패 → 로그아웃까지 갔다.</li>
 * </ul>
 * 로그에는 이메일 원문을 남기지 않는다 (회원 ID·마스킹 값만, 성공 로그는 DEBUG).
 */
@Slf4j
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Set<String> PUBLIC_AUTH_PATHS = Set.of(
            "/auth/login", "/auth/signup", "/auth/check-email", "/auth/refresh", "/auth/account/restore",
            "/auth/logout/refresh-token", "/oauth2/kakao/token", "/oauth2/apple/token", "/oauth2/google/token");

    private final JwtTokenProvider jwtTokenProvider;
    private final UserDetailsService userDetailsService;
    private final TrustedProxyService trustedProxyService;

    public JwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider, UserDetailsService userDetailsService,
                                   TrustedProxyService trustedProxyService) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.userDetailsService = userDetailsService;
        this.trustedProxyService = trustedProxyService;
    }

    /** 토큰 처리 결과: 계속 진행, 또는 응답을 쓰고 멈춤 (403 탈퇴 유예 / 503 장애) */
    private sealed interface Outcome {
        record Continue() implements Outcome {}
        record DeletionScheduled(AccountDeletionScheduledException error) implements Outcome {}
        record Unavailable() implements Outcome {}
    }

    private static final Outcome CONTINUE = new Outcome.Continue();

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {

        String token = BearerTokens.resolve(request).orElse(null);
        String clientIp = trustedProxyService.resolveClientIp(request).orElse("unknown");
        MDC.put("security.clientIp", clientIp);
        MDC.put("security.userAgent", sanitizeForLogging(request.getHeader("User-Agent"), 50));

        try {
            Outcome outcome = token == null ? CONTINUE : authenticate(token, request);
            if (outcome instanceof Outcome.DeletionScheduled deletionScheduled) {
                SecurityContextHolder.clearContext();
                SecurityErrorResponseWriter.write(request, response, deletionScheduled.error());
            } else if (outcome instanceof Outcome.Unavailable) {
                SecurityContextHolder.clearContext();
                response.setHeader("Retry-After", "5");
                SecurityErrorResponseWriter.write(request, response, HttpStatus.SERVICE_UNAVAILABLE,
                        ErrorCode.SERVICE_UNAVAILABLE.getCode(), ErrorCode.SERVICE_UNAVAILABLE.getMessage());
            } else {
                filterChain.doFilter(request, response);
            }
        } finally {
            MDC.remove("security.clientIp");
            MDC.remove("security.userAgent");
            MDC.remove("security.authenticatedUser");
            MDC.remove(MDCUtil.USER_ID);
        }
    }

    private Outcome authenticate(String token, HttpServletRequest request) {
        String method = request.getMethod();
        String path = RequestPaths.lookupPath(request).orElse("?");
        try {
            if (!jwtTokenProvider.validateToken(token)) {
                log.debug("[SECURITY] JWT token validation failed - method={} uri={}", method, path);
                return CONTINUE;
            }
            String loginId = jwtTokenProvider.getLoginIdFromToken(token);
            Long tokenMemberId = jwtTokenProvider.getMemberIdFromToken(token);
            UserDetails userDetails = userDetailsService.loadUserByUsername(loginId);
            Long memberId = null;
            if (userDetails instanceof CustomUserDetails customUserDetails) {
                if (tokenMemberId == null || !tokenMemberId.equals(customUserDetails.getMemberId())) {
                    // subject 로 찾은 회원과 토큰의 memberId 가 다르다 (탈퇴 후 같은 이메일로 다시 가입한 다른 회원 등) → 인증하지 않음
                    log.info("[SECURITY] JWT memberId 와 subject 의 회원이 다름 - 인증하지 않음 - method={} uri={}", method, path);
                    return CONTINUE;
                }
                if (!customUserDetails.isEnabled()) {
                    if (isPublicAuthPath(request)) {
                        // 탈퇴 유예 회원의 오래된 Authorization 헤더가 붙은 로그인·복구 요청 → 인증 없이 그대로
                        return CONTINUE;
                    }
                    return new Outcome.DeletionScheduled(
                            AccountDeletionScheduledException.of(customUserDetails.getMember().getDeletionDueAt()));
                }
                memberId = customUserDetails.getMemberId();
                // 컨트롤러가 "이 기기" 세션을 알 수 있게 sid 를 주체에 싣는다
                userDetails = customUserDetails.withSessionId(jwtTokenProvider.getSessionIdFromToken(token));
            }

            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities()));
            String principal = memberId != null ? "memberId:" + memberId : SensitiveDataMasker.maskEmail(loginId);
            MDC.put("security.authenticatedUser", principal);
            MDC.put(MDCUtil.USER_ID, principal);
            request.setAttribute(LoggingConstants.AUTHENTICATED_PRINCIPAL_ATTRIBUTE, principal);
            log.debug("[SECURITY] Authentication successful - user={} method={} uri={}", principal, method, path);
            return CONTINUE;
        } catch (AuthenticationException | JwtException | IllegalArgumentException | IllegalStateException e) {
            // 인증 실패 (탈퇴로 지워진 회원, 해석할 수 없는 토큰 등) → 인증 없이 계속, 보호된 API 는 401
            SecurityContextHolder.clearContext();
            log.debug("[SECURITY] JWT authentication failed - method={} uri={} reason={}", method, path,
                    e.getClass().getSimpleName());
            return CONTINUE;
        } catch (RuntimeException e) {
            // DB·Redis 장애 등: 로그아웃시키는 401 대신 503 (앱은 잠시 뒤 다시 시도)
            log.error("[SECURITY] Authentication infrastructure error - method={} uri={} error={}", method, path,
                    e.getClass().getSimpleName(), e);
            return new Outcome.Unavailable();
        }
    }

    /** 인증 없이 부르는 로그인·복구 API (탈퇴 유예 회원의 오래된 Authorization 헤더가 붙어 와도 막지 않는다) */
    private static boolean isPublicAuthPath(HttpServletRequest request) {
        return RequestPaths.lookupPath(request).map(PUBLIC_AUTH_PATHS::contains).orElse(false);
    }

    /**
     * Sanitizes input strings for safe logging, preventing log injection attacks
     * @param input the input string to sanitize
     * @param maxLength maximum length of the output string
     * @return sanitized string safe for logging
     */
    private String sanitizeForLogging(String input, int maxLength) {
        if (input == null) {
            return "unknown";
        }

        // Remove potential log injection characters (newlines, carriage returns, etc.)
        String sanitized = input.replaceAll("[\r\n\t]", "_")
                               .replaceAll("[\\p{Cntrl}]", "_");

        // Limit length to prevent log bloat
        if (sanitized.length() > maxLength) {
            sanitized = sanitized.substring(0, maxLength) + "...";
        }

        return sanitized;
    }
}
