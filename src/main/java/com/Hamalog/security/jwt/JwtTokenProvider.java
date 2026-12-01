package com.Hamalog.security.jwt;

import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;
import jakarta.annotation.PostConstruct;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import javax.crypto.SecretKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class JwtTokenProvider {

    private static final Logger log = LoggerFactory.getLogger(JwtTokenProvider.class);

    private SecretKey secretKey;
    private final String fallbackSecret;
    private final long validityInMilliseconds;
    private final TokenBlacklistService tokenBlacklistService;
    private final RevokedSessionRegistry revokedSessionRegistry;
    private final Environment environment;
    private final String issuer;

    /** 로그인 세션 ID 클레임. 세션을 끝내면 이 값으로 access token 을 즉시 막는다 */
    public static final String SESSION_ID_CLAIM = "sid";

    public JwtTokenProvider(
            @Value("${jwt.secret:}") String fallbackSecret,
            @Value("${jwt.expiry:3600000}") long validityInMilliseconds,
            @Value("${jwt.issuer:hamalog}") String issuer,
            TokenBlacklistService tokenBlacklistService,
            RevokedSessionRegistry revokedSessionRegistry,
            Environment environment) {
        this.fallbackSecret = fallbackSecret;
        this.validityInMilliseconds = validityInMilliseconds;
        this.issuer = issuer;
        this.tokenBlacklistService = tokenBlacklistService;
        this.revokedSessionRegistry = revokedSessionRegistry;
        this.environment = environment;
    }

    /**
     * Access Token 유효 시간(초). 로그인/갱신 응답의 expires_in 으로 쓰인다.
     */
    public long getAccessTokenValiditySeconds() {
        return validityInMilliseconds / 1000;
    }

    @PostConstruct
    protected void init() {
        // Check if running in production profile
        boolean isProduction = environment.getActiveProfiles().length > 0 && 
                              java.util.Arrays.asList(environment.getActiveProfiles()).contains("prod");
        
        // ✅ 환경 변수 우선순위: 1) JWT_SECRET 환경변수, 2) properties 파일
        String secret = System.getenv("JWT_SECRET");
        if (secret == null || secret.trim().isEmpty()) {
            secret = fallbackSecret;
        }

        if (secret != null && !secret.trim().isEmpty()) {
            log.info("[JWT_PROVIDER] Using JWT secret from configuration (length: {} bytes)", secret.length());
        }
        
        if (secret == null || secret.trim().isEmpty()) {
            if (isProduction) {
                String errorMessage = String.format(
                    "⛔ JWT 비밀키가 설정되지 않았습니다. 프로덕션 환경에서는 반드시 설정해야 합니다.\n" +
                    "현재 jwt.secret 상태: %s\n" +
                    "해결 방법:\n" +
                    "1. 환경 변수 설정: export JWT_SECRET=$(openssl rand -base64 32)\n" +
                    "2. application-prod.properties: jwt.secret=<Base64 인코딩된 256비트 키>\n" +
                    "3. 키 생성 예시: openssl rand -base64 32",
                    describeSecret(secret)
                );
                log.error("[JWT_PROVIDER] {}", errorMessage);
                throw new IllegalStateException(errorMessage);
            }
            
            // Generate secure random key for development
            log.warn("⚠️ [JWT_PROVIDER] JWT secret not configured. Generating random key for DEVELOPMENT ONLY.");
            log.warn("⚠️ [JWT_PROVIDER] This key will change on every restart. Set JWT_SECRET environment variable for persistent sessions.");

            byte[] randomKey = new byte[32]; // 256 bits
            new SecureRandom().nextBytes(randomKey);
            this.secretKey = Keys.hmacShaKeyFor(randomKey);
            return;
        }
        
        // 저장소에 공개된 개발·테스트 키나 자리표시자는 local·test 프로필에서만 쓸 수 있다
        com.Hamalog.security.KnownDevelopmentKeys.rejectOutsideDevelopment(secret, environment, "JWT_SECRET(jwt.secret)");

        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(secret);
        } catch (IllegalArgumentException e) {
            log.error("[JWT_PROVIDER] JWT secret must be Base64 encoded");
            throw new IllegalStateException("JWT 비밀키는 Base64로 인코딩되어야 합니다. 올바른 Base64 형식의 256비트 키를 사용하세요.", e);
        }
        
        if (keyBytes.length < 32) {
            log.error("[JWT_PROVIDER] JWT secret is too short: {} bits (minimum: 256 bits)", keyBytes.length * 8);
            throw new IllegalStateException("JWT 비밀키는 최소 256비트(32바이트)여야 합니다. 현재 키 길이: " + (keyBytes.length * 8) + "비트");
        }
        
        this.secretKey = Keys.hmacShaKeyFor(keyBytes);
        
        if (!isProduction) {
            log.info("[JWT_PROVIDER] ✅ JWT configured successfully with {} bits key", keyBytes.length * 8);
        } else {
            log.info("[JWT_PROVIDER] ✅ JWT configured successfully for production");
        }
    }

    /**
     * 로그인 세션에 묶인 access token. 로그인·갱신은 모두 이 메서드로 발급한다 (sid 없는 토큰은 발급하지 않는다).
     */
    public String createAccessToken(String loginId, Long memberId, String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            throw new IllegalArgumentException("sessionId must not be blank when creating an access token");
        }
        return createToken(loginId, memberId, Map.of(SESSION_ID_CLAIM, sessionId));
    }

    private String createToken(String loginId, Long memberId, Map<String, Object> extraClaims) {
        if (memberId == null) {
            throw new IllegalArgumentException("memberId must not be null when creating a token");
        }
        Date now = new Date();
        Date expiry = new Date(now.getTime() + validityInMilliseconds);

        JwtBuilder builder = Jwts.builder()
                .subject(loginId)
                .issuedAt(now)
                .expiration(expiry)
                .issuer(issuer)
                .claim("memberId", memberId);

        if (extraClaims != null && !extraClaims.isEmpty()) {
            Map<String, Object> sanitizedClaims = new HashMap<>(extraClaims);
            sanitizedClaims.remove("memberId");
            builder.claims(sanitizedClaims);
        }

        return builder
                .signWith(secretKey)
                .compact();
    }

    public boolean validateToken(String token) {
        if (tokenBlacklistService.isTokenBlacklisted(token)) {
            log.info("JWT 토큰이 블랙리스트에 있습니다");
            return false;
        }
        try {
            Claims claims = parseClaims(token);
            String sessionId = claims.get(SESSION_ID_CLAIM, String.class);
            if (!StringUtils.hasText(sessionId)) {
                // 세션(sid) 없는 토큰은 세션 종료·로그아웃으로 막을 수 없으므로 받지 않는다 (세션 도입 전 토큰은 이미 만료됨)
                log.info("JWT 에 로그인 세션(sid)이 없음 - 거부");
                return false;
            }
            if (revokedSessionRegistry.isRevoked(sessionId)) {
                log.info("JWT 의 로그인 세션이 종료됨");
                return false;
            }
            return true;
        } catch (ExpiredJwtException e) {
            log.info("JWT 만료됨");
        } catch (UnsupportedJwtException e) {
            log.warn("JWT 지원하지 않는 형식");
        } catch (MalformedJwtException e) {
            log.warn("JWT 위조 또는 변조 가능");
        } catch (SignatureException | IllegalArgumentException e) {
            log.warn("JWT 서명 오류 및 잘못된 토큰");
        } catch (JwtException e) {
            // 위에 없는 JJWT 오류 - 예: 헤더 alg 가 HS384·HS512 면 256비트 키로 검증할 수 없어 WeakKeyException.
            // 예전에는 밖으로 던져 호출하는 쪽마다 처리가 달랐다 (이 메서드는 '유효한가' 만 답한다)
            log.warn("JWT 검증 실패: {}", e.getClass().getSimpleName());
        } catch (IllegalStateException e) {
            log.warn("JWT 유효성 검증 실패: {}", e.getMessage());
        }
        return false;
    }

    /**
     * 서명·만료·발급자만 확인하고 회원 ID 를 꺼낸다 (블랙리스트·세션 종료는 보지 않음).
     * 레이트 리밋을 회원 단위로 셀 때 쓴다 — 인증 자체는 {@link #validateToken} 으로 한다.
     *
     * @return 서명이 맞는 토큰의 memberId, 아니면 empty
     */
    public java.util.Optional<Long> peekMemberId(String token) {
        if (!StringUtils.hasText(token)) {
            return java.util.Optional.empty();
        }
        try {
            Object memberId = parseClaims(token).get("memberId");
            return memberId instanceof Number number ? java.util.Optional.of(number.longValue()) : java.util.Optional.empty();
        } catch (JwtException | IllegalArgumentException | IllegalStateException e) {
            return java.util.Optional.empty();
        }
    }

    public String getLoginIdFromToken(String token) {
        return parseClaims(token).getSubject();
    }

    /** 토큰의 memberId 클레임 (없거나 숫자가 아니면 null). 인증 필터가 subject 로 찾은 회원과 맞는지 본다 */
    public Long getMemberIdFromToken(String token) {
        return parseClaims(token).get("memberId") instanceof Number number ? number.longValue() : null;
    }

    public Claims getAllClaims(String token) {
        return parseClaims(token);
    }

    /** 토큰의 로그인 세션 ID ({@link #validateToken} 을 통과한 토큰에는 항상 있다) */
    public String getSessionIdFromToken(String token) {
        return parseClaims(token).get(SESSION_ID_CLAIM, String.class);
    }

    private Claims parseClaims(String token) {
        Claims claims = Jwts.parser()
                .clockSkewSeconds(60)
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        if (!issuer.equals(claims.getIssuer())) {
            throw new IllegalStateException("Unexpected token issuer: " + claims.getIssuer());
        }
        return claims;
    }

    private String describeSecret(String secret) {
        if (!StringUtils.hasText(secret)) {
            return "<empty>";
        }
        return "<configured, length=" + secret.length() + ">";
    }
}
