package com.Hamalog.security.filter;

import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.RequestPaths;
import com.Hamalog.security.SecurityErrorResponseWriter;
import com.Hamalog.service.security.RateLimitingService;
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
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 인증·건강 기록 API 레이트 리밋.
 *
 * <p>경로는 디스패처와 같은 디코딩·정규화 경로({@link RequestPaths})로 비교한다. 예전에는 원문 URI 로 비교해
 * {@code /auth/%6Cogin} 이 인증 레이트 리밋을 빠져나가면서 로그인 핸들러로 갔다.
 * 인코딩된 구분자 등 뜻이 모호한 경로는 여기서 400 INVALID_REQUEST_PATH 로 끝낸다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "spring.data.redis.host")
public class RateLimitingFilter extends OncePerRequestFilter {

    private final RateLimitingService rateLimitingService;
    private final TrustedProxyService trustedProxyService;

    private static final Set<String> AUTH_ENDPOINTS = Set.of(
        "/auth/login",
        "/auth/signup",
        "/auth/check-email",
        "/auth/logout",
        "/auth/account/restore",
        "/oauth2/kakao/token",
        "/oauth2/apple/token"
    );

    private static final Set<String> PROTECTED_ENDPOINTS = Set.of(
        "/medication-record",
        "/medication-doses",
        "/medication-schedule",
        "/side-effect"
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
        String requestURI = lookupPath.get();
        String clientIp = getClientIpAddress(request);

        boolean isAuthEndpoint = AUTH_ENDPOINTS.contains(requestURI);
        boolean isProtectedEndpoint = PROTECTED_ENDPOINTS.stream()
            .anyMatch(requestURI::startsWith);
        
        if (!isAuthEndpoint && !isProtectedEndpoint) {
            filterChain.doFilter(request, response);
            return;
        }

        String rateLimitKey = RateLimitingService.createIpKey(clientIp);
        
        boolean allowed;
        if (isAuthEndpoint) {
            allowed = rateLimitingService.tryConsumeAuthRequest(rateLimitKey);
        } else {
            allowed = rateLimitingService.tryConsumeApiRequest(rateLimitKey);
        }
        
        if (!allowed) {
            handleRateLimitExceeded(request, response, clientIp, requestURI, isAuthEndpoint);
            return;
        }
        
        addRateLimitHeaders(response, rateLimitKey, isAuthEndpoint);
        
        filterChain.doFilter(request, response);
    }

    private void handleRateLimitExceeded(HttpServletRequest request, HttpServletResponse response, String clientIp,
                                       String requestURI, boolean isAuthEndpoint) throws IOException {

        log.warn("Rate limit exceeded - IP: {}, URI: {}, Auth endpoint: {}",
                clientIp, requestURI, isAuthEndpoint);

        // 다른 에러와 같은 표준 형식 {code, message, path, violations, timestamp, traceId}
        SecurityErrorResponseWriter.write(request, response, HttpStatus.TOO_MANY_REQUESTS,
                "TOO_MANY_REQUESTS",
                isAuthEndpoint
                        ? "인증 요청이 너무 많아요. 잠시 후 다시 시도해 주세요."
                        : "요청이 너무 많아요. 잠시 후 다시 시도해 주세요.");
    }

    private void addRateLimitHeaders(HttpServletResponse response, String rateLimitKey, 
                                   boolean isAuthEndpoint) {
        try {
            RateLimitingService.RateLimitInfo rateLimitInfo = 
                rateLimitingService.getRateLimitInfo(rateLimitKey, isAuthEndpoint);
            
            response.setHeader("X-RateLimit-Limit-Minute", 
                String.valueOf(rateLimitInfo.maxRequestsPerMinute()));
            response.setHeader("X-RateLimit-Limit-Hour", 
                String.valueOf(rateLimitInfo.maxRequestsPerHour()));
            response.setHeader("X-RateLimit-Remaining", 
                String.valueOf(rateLimitInfo.remainingRequestsThisMinute()));
            
        } catch (Exception e) {
            log.warn("Failed to add rate limit headers", e);
        }
    }

    private String getClientIpAddress(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        if (!trustedProxyService.isTrustedProxy(remoteAddr)) {
            return remoteAddr;
        }

        return trustedProxyService.extractClientIp(request.getHeader("X-Forwarded-For"))
                .orElse(remoteAddr);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // 정적 리소스·헬스체크만 건너뛴다. 모호한 경로는 건너뛰지 않고 doFilterInternal 에서 거절한다
        String requestURI = RequestPaths.lookupPath(request).orElse(null);
        if (requestURI == null) {
            return false;
        }
        return requestURI.startsWith("/static/") ||
               requestURI.startsWith("/css/") || 
               requestURI.startsWith("/js/") || 
               requestURI.startsWith("/images/") ||
               requestURI.startsWith("/favicon.ico") ||
               requestURI.startsWith("/actuator/health");
    }
}