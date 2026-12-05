package com.Hamalog.service.oauth2;

import com.Hamalog.config.GoogleLoginProperties;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.service.oauth2.GooglePublicKeyClient.GooglePublicKeys;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Header;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.ProtectedHeader;
import java.security.Key;
import java.security.PublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Google ID 토큰 검증 (서버가 직접, Google 의 tokeninfo API 를 부르지 않는다)
 *
 * <p>Google 문서 "Verify the Google ID token on your server side" 의 조건을 그대로 따른다:
 * <ul>
 *   <li>서명: Google JWKS({@code hamalog.oauth2.google.keys-url}) 에서 헤더의 kid 로 고른 RSA 키, RS256 만.
 *       키는 응답의 {@code Cache-Control: max-age} 동안 캐시하고(없으면 {@code keys-cache-fallback-seconds}),
 *       모르는 kid 가 오면 한 번 다시 받는다 (마지막으로 받은 지 {@link #MIN_REFRESH_INTERVAL} 이 지났을 때만 —
 *       위조 토큰으로 Google 을 두드리지 않게).</li>
 *   <li>{@code iss} ∈ {@link #ISSUERS}, {@code aud} 의 모든 값이 설정한 클라이언트 ID 중 하나
 *       ({@code GOOGLE_CLIENT_IDS}), {@code exp}·{@code iat} 필수 (허용 오차 {@value #CLOCK_SKEW_SECONDS}초).</li>
 *   <li>{@code email_verified == true}. 회원 식별은 {@code sub} 로만 한다 (Google: 이메일은 바뀔 수 있고 한 계정에 여럿일 수 있다).</li>
 * </ul>
 * 시각은 업무 Clock 빈이 아니라 시스템 시계(인프라 시각)를 쓴다 — 로컬 개발 시계를 옮겨도 토큰 만료 판단이 실제 시각이어야 한다.
 * 클라이언트 ID 가 하나도 없으면 토큰을 보지 않고 503 GOOGLE_LOGIN_NOT_CONFIGURED.
 */
@Slf4j
@Component
public class GoogleIdTokenVerifier {

    /** Google 문서: iss 는 accounts.google.com 또는 https://accounts.google.com */
    static final Set<String> ISSUERS = Set.of("accounts.google.com", "https://accounts.google.com");
    static final long CLOCK_SKEW_SECONDS = 60;
    /** 모르는 kid 로 공개키를 다시 받는 최소 간격 */
    static final Duration MIN_REFRESH_INTERVAL = Duration.ofMinutes(1);
    /** max-age 가 0·아주 작아도 이만큼은 캐시한다 (요청마다 Google 을 부르지 않게) */
    static final Duration MIN_CACHE_TTL = Duration.ofMinutes(1);
    /** max-age 가 아주 커도 이 이상은 캐시하지 않는다 */
    static final Duration MAX_CACHE_TTL = Duration.ofDays(1);
    private static final String ALGORITHM = "RS256";

    private final GooglePublicKeyClient publicKeyClient;
    private final GoogleLoginProperties properties;
    private final Clock clock;

    private Map<String, PublicKey> cachedKeys = Map.of();
    private Instant fetchedAt = Instant.EPOCH;
    private Instant cacheExpiresAt = Instant.EPOCH;

    @Autowired
    public GoogleIdTokenVerifier(GooglePublicKeyClient publicKeyClient, GoogleLoginProperties properties) {
        this(publicKeyClient, properties, Clock.systemUTC());
    }

    GoogleIdTokenVerifier(GooglePublicKeyClient publicKeyClient, GoogleLoginProperties properties, Clock clock) {
        this.publicKeyClient = publicKeyClient;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 클라이언트가 보낸 Google ID 토큰 검증
     *
     * @param idToken Google ID 토큰 (JWT, GIS 응답의 credential)
     * @return 검증된 sub·이메일·이름
     * @throws CustomException GOOGLE_LOGIN_NOT_CONFIGURED(클라이언트 ID 미설정), GOOGLE_TOKEN_INVALID(서명·iss·aud·exp·iat·
     *                         email_verified·sub 불일치), GOOGLE_API_ERROR / EXTERNAL_API_TIMEOUT(공개키 조회 실패)
     */
    public GoogleIdentity verify(String idToken) {
        Set<String> clientIds = properties.allowedClientIds();
        if (clientIds.isEmpty()) {
            log.error("[GOOGLE] hamalog.oauth2.google.client-ids(GOOGLE_CLIENT_IDS) 가 설정되지 않아 Google 로그인을 거부합니다");
            throw new CustomException(ErrorCode.GOOGLE_LOGIN_NOT_CONFIGURED);
        }
        Claims claims = parse(idToken);
        Instant now = clock.instant();

        if (claims.getIssuer() == null || !ISSUERS.contains(claims.getIssuer())) {
            throw invalid("iss 불일치");
        }
        Set<String> audience = claims.getAudience();
        // OIDC Core 3.1.3.7: 우리 클라이언트가 aud 에 없거나, 믿지 않는 다른 aud 가 섞여 있으면 거부
        if (audience == null || audience.isEmpty() || !clientIds.containsAll(audience)) {
            throw invalid("aud 불일치");
        }
        // exp 는 jjwt 가 (있을 때만) 확인한다. 없는 토큰·미래에 발급된 토큰은 여기서 거부
        if (claims.getExpiration() == null) {
            throw invalid("exp 없음");
        }
        Date issuedAt = claims.getIssuedAt();
        if (issuedAt == null || issuedAt.toInstant().isAfter(now.plusSeconds(CLOCK_SKEW_SECONDS))) {
            throw invalid("iat 없음 또는 미래");
        }
        if (!isTrue(claims.get("email_verified"))) {
            throw invalid("email_verified 가 true 가 아님");
        }
        if (!StringUtils.hasText(claims.getSubject())) {
            throw invalid("sub 없음");
        }
        return new GoogleIdentity(claims.getSubject(), stringClaim(claims, "email"), stringClaim(claims, "name"));
    }

    private Claims parse(String idToken) {
        try {
            return Jwts.parser()
                    .keyLocator(this::publicKeyFor)
                    .clockSkewSeconds(CLOCK_SKEW_SECONDS)
                    .clock(() -> Date.from(clock.instant()))
                    .build()
                    .parseSignedClaims(idToken)
                    .getPayload();
        } catch (CustomException e) {
            throw e;
        } catch (JwtException | IllegalArgumentException e) {
            // 서명 불일치·만료·형식 오류. 토큰 값은 로그에 남기지 않는다
            throw invalid("JWT 검증 실패 " + e.getClass().getSimpleName());
        }
    }

    private synchronized Key publicKeyFor(Header header) {
        String kid = header instanceof ProtectedHeader protectedHeader ? protectedHeader.getKeyId() : null;
        if (!ALGORITHM.equals(header.getAlgorithm()) || !StringUtils.hasText(kid)) {
            throw invalid("alg 가 RS256 이 아니거나 kid 없음");
        }
        Instant now = clock.instant();
        boolean expired = !now.isBefore(cacheExpiresAt);
        boolean unknownKid = !cachedKeys.containsKey(kid);
        if (expired || (unknownKid && !now.isBefore(fetchedAt.plus(MIN_REFRESH_INTERVAL)))) {
            refreshKeys(now);
        }
        PublicKey key = cachedKeys.get(kid);
        if (key == null) {
            throw invalid("알 수 없는 kid " + kid);
        }
        return key;
    }

    private void refreshKeys(Instant now) {
        GooglePublicKeys fetched = publicKeyClient.fetchPublicKeys();
        Duration ttl = cacheTtl(fetched);
        cachedKeys = fetched.keys();
        fetchedAt = now;
        cacheExpiresAt = now.plus(ttl);
        log.info("[GOOGLE] 공개키 {}개를 받음 - {}초 동안 캐시", cachedKeys.size(), ttl.toSeconds());
    }

    private Duration cacheTtl(GooglePublicKeys fetched) {
        Duration ttl = fetched.maxAge().orElse(Duration.ofSeconds(properties.getKeysCacheFallbackSeconds()));
        if (ttl.compareTo(MIN_CACHE_TTL) < 0) {
            return MIN_CACHE_TTL;
        }
        return ttl.compareTo(MAX_CACHE_TTL) > 0 ? MAX_CACHE_TTL : ttl;
    }

    private static CustomException invalid(String reason) {
        log.warn("[GOOGLE] ID 토큰 거부: {}", reason);
        return new CustomException(ErrorCode.GOOGLE_TOKEN_INVALID);
    }

    /** email_verified 는 boolean 이 정상이지만, 예전 토큰처럼 문자열 "true" 로 와도 받는다 */
    private static boolean isTrue(Object value) {
        return Boolean.TRUE.equals(value) || "true".equals(value);
    }

    private static String stringClaim(Claims claims, String name) {
        return claims.get(name) instanceof String text ? text : null;
    }
}
