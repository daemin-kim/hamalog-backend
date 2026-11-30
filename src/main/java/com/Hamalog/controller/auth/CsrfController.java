package com.Hamalog.controller.auth;

import com.Hamalog.config.ApiVersion;
import com.Hamalog.security.csrf.CsrfTokenProvider;
import com.Hamalog.security.filter.TrustedProxyService;
import com.Hamalog.security.jwt.BearerTokens;
import com.Hamalog.security.jwt.JwtTokenProvider;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * CSRF 토큰 관리 컨트롤러
 * SPA 클라이언트가 CSRF 토큰을 요청할 수 있는 엔드포인트 제공
 *
 * <p>{@code hamalog.security.csrf-endpoints.enabled=false} 면 빈이 없어 두 경로 모두 404 다 (운영 prod 프로필 기본값).
 * 앱은 Bearer 토큰만 써서 CSRF 대상이 아니고(EXPO_PUBLIC_CSRF_ENABLED 기본 false) 이 경로를 부르지 않는다.
 * 그런데 /auth/csrf-status 는 로그인 ID 를 돌려주고 /auth/csrf-token 은 부를 때마다 Redis 에 쓴다 (2026-11 보안 점검).
 * 쿠키로 인증하는 웹 OAuth2 흐름을 다시 쓰게 되면 켠다.
 */
@Tag(name = "CSRF API", description = "CSRF 토큰 관리 API")
@ConditionalOnProperty(name = "hamalog.security.csrf-endpoints.enabled", havingValue = "true", matchIfMissing = true)
@RestController
@RequestMapping(ApiVersion.AUTH)
@RequiredArgsConstructor
@Slf4j
public class CsrfController {

    private final CsrfTokenProvider csrfTokenProvider;
    private final JwtTokenProvider jwtTokenProvider;
    private final TrustedProxyService trustedProxyService;

    /**
     * CSRF 토큰 발급
     * 인증된 사용자에게 CSRF 토큰을 제공
     * 
     * @param request HTTP 요청
     * @return CSRF 토큰과 메타데이터
     */
    @Operation(summary = "CSRF 토큰 발급",
            description = "SPA 클라이언트용 CSRF 토큰을 발급합니다. POST, PUT, DELETE 요청 전 반드시 발급받아야 합니다. TTL: 60분")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "CSRF 토큰 발급 성공"),
        @ApiResponse(responseCode = "401", description = "인증 실패 (유효한 JWT 토큰 필요)",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
        @ApiResponse(responseCode = "500", description = "서버 내부 오류",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse")))
    })
    @GetMapping("/csrf-token")
    public ResponseEntity<Map<String, Object>> getCsrfToken(HttpServletRequest request) {
        try {
            // JWT 토큰에서 사용자 ID 추출
            String userId = extractUserIdFromJwt(request);
            if (userId == null) {
                log.warn("CSRF 토큰 요청 실패: 유효한 JWT 토큰이 없음. IP: {}", getClientIp(request));
                return ResponseEntity.status(401)
                    .body(createErrorResponse("UNAUTHORIZED", "인증이 필요합니다"));
            }

            // CSRF 토큰 생성
            String csrfToken = csrfTokenProvider.generateToken(userId);
            
            Map<String, Object> response = new HashMap<>();
            response.put("csrfToken", csrfToken);
            response.put("headerName", "X-CSRF-TOKEN");
            response.put("expiryMinutes", 60);
            response.put("storage", csrfTokenProvider.isFallbackActive() ? "fallback" : "redis");
            response.put("timestamp", java.time.Instant.now().toString());
            
            log.debug("CSRF 토큰 발급 완료. User: {}", com.Hamalog.logging.SensitiveDataMasker.maskEmail(userId));
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            log.error("CSRF 토큰 발급 중 오류 발생", e);
            log.error("요청자 IP: {}", getClientIp(request));
            return ResponseEntity.status(500)
                .body(createErrorResponse("INTERNAL_ERROR", "토큰 발급 중 오류가 발생했습니다"));
        }
    }

    /**
     * CSRF 토큰 검증 상태 확인 (개발/디버깅용)
     * 
     * @param request HTTP 요청
     * @return 토큰 검증 상태
     */
    @Operation(summary = "CSRF 토큰 상태 확인",
            description = "현재 CSRF 토큰의 유효성을 확인합니다. 개발/디버깅 용도로 사용됩니다.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "상태 확인 성공"),
        @ApiResponse(responseCode = "401", description = "인증 실패",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
        @ApiResponse(responseCode = "500", description = "서버 내부 오류",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse")))
    })
    @GetMapping("/csrf-status")
    public ResponseEntity<Map<String, Object>> getCsrfStatus(HttpServletRequest request) {
        try {
            String userId = extractUserIdFromJwt(request);
            if (userId == null) {
                return ResponseEntity.status(401)
                    .body(createErrorResponse("UNAUTHORIZED", "인증이 필요합니다"));
            }

            String csrfToken = request.getHeader("X-CSRF-TOKEN");
            boolean isValid = csrfTokenProvider.validateToken(userId, csrfToken);
            
            Map<String, Object> response = new HashMap<>();
            response.put("userId", userId);
            response.put("csrfTokenPresent", StringUtils.hasText(csrfToken));
            response.put("csrfTokenValid", isValid);
            response.put("storage", csrfTokenProvider.isFallbackActive() ? "fallback" : "redis");
            response.put("timestamp", java.time.Instant.now().toString());
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            log.error("CSRF 상태 확인 중 오류 발생", e);
            log.error("요청자 IP: {}", getClientIp(request));
            return ResponseEntity.status(500)
                .body(createErrorResponse("INTERNAL_ERROR", "상태 확인 중 오류가 발생했습니다"));
        }
    }

    /**
     * JWT 토큰에서 사용자 ID 추출
     */
    private String extractUserIdFromJwt(HttpServletRequest request) {
        String token = BearerTokens.resolve(request).orElse(null);
        if (token == null) {
            return null;
        }
        try {
            if (jwtTokenProvider.validateToken(token)) {
                return jwtTokenProvider.getLoginIdFromToken(token);
            }
        } catch (Exception e) {
            log.debug("JWT 토큰 추출 실패: {}", e.getMessage());
        }
        
        return null;
    }

    /**
     * 클라이언트 IP 주소 추출
     */
    private String getClientIp(HttpServletRequest request) {
        String clientIp = trustedProxyService.resolveClientIp(request)
                .orElseGet(() -> !StringUtils.hasText(request.getRemoteAddr()) ? "unknown" : request.getRemoteAddr());
        if (!StringUtils.hasText(clientIp)) {
            throw new IllegalStateException("Unable to resolve client IP");
        }
        return clientIp;
    }

    /**
     * 에러 응답 생성
     */
    private Map<String, Object> createErrorResponse(String errorCode, String message) {
        Map<String, Object> error = new HashMap<>();
        error.put("error", errorCode);
        error.put("message", message);
        error.put("timestamp", java.time.Instant.now().toString());
        return error;
    }
}