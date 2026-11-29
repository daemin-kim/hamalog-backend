package com.Hamalog.service.oauth2;

import com.Hamalog.config.AppleLoginProperties;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.ProtectedHeader;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Apple 이 서명한 JWT(identity token, 서버 간 알림 payload) 검증
 *
 * <ul>
 *   <li>서명: Apple JWKS 에서 헤더의 kid 로 고른 RSA 키 (RS256). 키는 캐시하고, 모르는 kid 가 오면 다시 받는다</li>
 *   <li>iss = https://appleid.apple.com, aud ∋ hamalog.oauth2.apple.client-id, exp (허용 오차 60초)</li>
 *   <li>nonce 필수: 앱은 원문 nonce 를 만들어 Apple 인증 요청에는 그 SHA-256 hex 를, 이 서버에는 원문을 보낸다.
 *       identity token 의 nonce 클레임이 SHA-256(원문) 과 같아야 한다. (토큰을 가로챈 사람은 토큰에서 해시만 볼 수 있고
 *       원문을 모르므로 재사용할 수 없다. 예전에는 nonce 가 선택이었고 원문 = 클레임도 받아 재사용 방지가 되지 않았다.)</li>
 * </ul>
 */
@Slf4j
@Component
public class AppleTokenVerifier {

    private static final long CLOCK_SKEW_SECONDS = 60;
    /** 모르는 kid 로 공개키를 다시 받는 최소 간격 (위조 토큰으로 Apple 을 두드리지 않게) */
    private static final Duration MIN_REFRESH_INTERVAL = Duration.ofMinutes(1);

    private final ApplePublicKeyClient publicKeyClient;
    private final AppleLoginProperties properties;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    private Map<String, PublicKey> cachedKeys = Map.of();
    private Instant fetchedAt = Instant.EPOCH;

    @Autowired
    public AppleTokenVerifier(ApplePublicKeyClient publicKeyClient, AppleLoginProperties properties,
                              ObjectMapper objectMapper) {
        this(publicKeyClient, properties, objectMapper, Clock.systemUTC());
    }

    AppleTokenVerifier(ApplePublicKeyClient publicKeyClient, AppleLoginProperties properties,
                       ObjectMapper objectMapper, Clock clock) {
        this.publicKeyClient = publicKeyClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /**
     * 앱이 보낸 identity token 검증
     *
     * @param identityToken Apple identity token (JWT)
     * @param nonce         앱이 만든 원문 nonce (Apple 에는 그 SHA-256 hex 를 넘긴다). 필수
     * @throws CustomException APPLE_TOKEN_INVALID(서명·iss·aud·exp·nonce 불일치·nonce 없음), APPLE_API_ERROR(공개키 조회 실패)
     */
    public AppleIdentity verifyIdentityToken(String identityToken, String nonce) {
        Claims claims = parse(identityToken, ErrorCode.APPLE_TOKEN_INVALID);
        if (!StringUtils.hasText(nonce) || !nonceMatches(claims.get("nonce", String.class), nonce)) {
            log.warn("[APPLE] identity token nonce 없음 또는 불일치");
            throw new CustomException(ErrorCode.APPLE_TOKEN_INVALID);
        }
        if (!StringUtils.hasText(claims.getSubject())) {
            throw new CustomException(ErrorCode.APPLE_TOKEN_INVALID);
        }
        String email = claims.get("email", String.class);
        return new AppleIdentity(claims.getSubject(), email, isTrue(claims.get("is_private_email")));
    }

    /**
     * Apple 서버 간 알림 payload 검증 후 events 클레임 해석
     *
     * @throws CustomException APPLE_NOTIFICATION_INVALID(서명·iss·aud·형식 오류), APPLE_API_ERROR(공개키 조회 실패)
     */
    public AppleNotificationEvent verifyNotification(String payload) {
        Claims claims = parse(payload, ErrorCode.APPLE_NOTIFICATION_INVALID);
        try {
            Object rawEvents = claims.get("events");
            // Apple 은 events 를 JSON 문자열로 보낸다 (객체로 오는 경우도 받는다)
            JsonNode events = rawEvents instanceof String text
                    ? objectMapper.readTree(text)
                    : objectMapper.valueToTree(rawEvents);
            String type = events.path("type").asText(null);
            String sub = events.path("sub").asText(null);
            if (!StringUtils.hasText(type) || !StringUtils.hasText(sub)) {
                throw new CustomException(ErrorCode.APPLE_NOTIFICATION_INVALID);
            }
            return new AppleNotificationEvent(type, sub, events.path("email").asText(null));
        } catch (CustomException e) {
            throw e;
        } catch (Exception e) {
            log.warn("[APPLE] 알림 events 를 해석하지 못했습니다: {}", e.getMessage());
            throw new CustomException(ErrorCode.APPLE_NOTIFICATION_INVALID);
        }
    }

    private Claims parse(String jwt, ErrorCode invalidCode) {
        if (!StringUtils.hasText(properties.getClientId())) {
            log.error("[APPLE] hamalog.oauth2.apple.client-id(APPLE_CLIENT_ID) 가 설정되지 않아 검증을 거부합니다");
            throw new CustomException(ErrorCode.APPLE_LOGIN_NOT_CONFIGURED);
        }
        try {
            return Jwts.parser()
                    .keyLocator(header -> publicKeyFor(header instanceof ProtectedHeader protectedHeader
                            ? protectedHeader.getKeyId() : null, invalidCode))
                    .requireIssuer(properties.getIssuer())
                    .requireAudience(properties.getClientId())
                    .clockSkewSeconds(CLOCK_SKEW_SECONDS)
                    .clock(() -> java.util.Date.from(clock.instant()))
                    .build()
                    .parseSignedClaims(jwt)
                    .getPayload();
        } catch (CustomException e) {
            throw e;
        } catch (JwtException | IllegalArgumentException e) {
            // 서명 불일치·만료·iss/aud 불일치·형식 오류. 토큰 값은 로그에 남기지 않는다
            log.warn("[APPLE] JWT 검증 실패: {}", e.getClass().getSimpleName());
            throw new CustomException(invalidCode);
        }
    }

    private synchronized Key publicKeyFor(String kid, ErrorCode invalidCode) {
        if (!StringUtils.hasText(kid)) {
            throw new CustomException(invalidCode);
        }
        Instant now = clock.instant();
        boolean expired = now.isAfter(fetchedAt.plusSeconds(properties.getKeysCacheSeconds()));
        boolean unknownKid = !cachedKeys.containsKey(kid);
        if (expired || (unknownKid && now.isAfter(fetchedAt.plus(MIN_REFRESH_INTERVAL)))) {
            cachedKeys = Map.copyOf(publicKeyClient.fetchPublicKeys());
            fetchedAt = now;
        }
        PublicKey key = cachedKeys.get(kid);
        if (key == null) {
            log.warn("[APPLE] 알 수 없는 kid: {}", kid);
            throw new CustomException(invalidCode);
        }
        return key;
    }

    /** 토큰의 nonce 클레임 = SHA-256(요청 원문) hex. 원문 = 클레임은 받지 않는다 (토큰만 가진 사람도 맞출 수 있으므로) */
    private static boolean nonceMatches(String tokenNonce, String requestNonce) {
        if (tokenNonce == null) {
            return false;
        }
        return constantTimeEquals(tokenNonce.toLowerCase(java.util.Locale.ROOT), sha256Hex(requestNonce));
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256Hex(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean isTrue(Object value) {
        return Boolean.TRUE.equals(value) || "true".equalsIgnoreCase(String.valueOf(value));
    }
}
