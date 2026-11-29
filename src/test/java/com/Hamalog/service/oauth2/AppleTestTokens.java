package com.Hamalog.service.oauth2;

import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;

/**
 * 테스트용 RSA 키로 서명한 Apple 형식 JWT (실제 Apple 키·네트워크 없이 검증 흐름을 돌리기 위한 것)
 */
public final class AppleTestTokens {

    public static final String KID = "test-kid-1";
    public static final String ISSUER = "https://appleid.apple.com";
    /** application-test.properties 의 hamalog.oauth2.apple.client-id */
    public static final String CLIENT_ID = "com.hamalog.app.test";

    private static final KeyPair KEY_PAIR = generate();
    private static final KeyPair OTHER_KEY_PAIR = generate();

    private AppleTestTokens() {
    }

    public static PublicKey publicKey() {
        return KEY_PAIR.getPublic();
    }

    /** ApplePublicKeyClient 가짜 응답 */
    public static Map<String, PublicKey> jwks() {
        return Map.of(KID, KEY_PAIR.getPublic());
    }

    /** 실제 JWKS 응답 JSON (RestTemplate 클라이언트 테스트용) */
    public static String jwksJson() {
        RSAPublicKey key = (RSAPublicKey) KEY_PAIR.getPublic();
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        return String.format("""
                {"keys":[{"kty":"RSA","kid":"%s","use":"sig","alg":"RS256","n":"%s","e":"%s"},
                         {"kty":"EC","kid":"ignored","crv":"P-256","x":"AA","y":"AA"}]}
                """, KID,
                encoder.encodeToString(unsigned(key.getModulus().toByteArray())),
                encoder.encodeToString(unsigned(key.getPublicExponent().toByteArray())));
    }

    /** 앱이 만든 원문 nonce (서버에 보내는 값) */
    public static final String NONCE = "test-nonce-0123456789";
    /** Apple 인증 요청에 넣는 값 = identity token 의 nonce 클레임 (SHA-256(NONCE) hex) */
    public static final String NONCE_HASH = sha256Hex(NONCE);

    public static String sha256Hex(String value) {
        return com.Hamalog.security.TokenDigests.sha256Hex(value);
    }

    /** 유효한 identity token (nonce 는 토큰의 nonce 클레임 그대로) */
    public static String identityToken(String sub, String email, String nonce) {
        return identityTokenBuilder(sub, email, nonce, KEY_PAIR.getPrivate()).compact();
    }

    /** 다른 키로 서명 (kid 는 같음) → 서명 검증 실패 */
    public static String identityTokenSignedByOtherKey(String sub) {
        return identityTokenBuilder(sub, null, NONCE_HASH, OTHER_KEY_PAIR.getPrivate()).compact();
    }

    public static JwtBuilder identityTokenBuilder(String sub, String email, String nonce, PrivateKey signingKey) {
        Instant now = Instant.now();
        JwtBuilder builder = Jwts.builder()
                .header().keyId(KID).and()
                .issuer(ISSUER)
                .audience().add(CLIENT_ID).and()
                .subject(sub)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(600)))
                .signWith(signingKey, Jwts.SIG.RS256);
        if (email != null) {
            builder.claim("email", email).claim("email_verified", "true")
                    .claim("is_private_email", String.valueOf(email.endsWith("@privaterelay.appleid.com")));
        }
        if (nonce != null) {
            builder.claim("nonce", nonce);
        }
        return builder;
    }

    public static PrivateKey privateKey() {
        return KEY_PAIR.getPrivate();
    }

    /** 서버 간 알림 payload (events 는 Apple 처럼 JSON 문자열) */
    public static String notification(String type, String sub) {
        Instant now = Instant.now();
        return Jwts.builder()
                .header().keyId(KID).and()
                .issuer(ISSUER)
                .audience().add(CLIENT_ID).and()
                .issuedAt(Date.from(now))
                .id("jti-" + now.toEpochMilli())
                .claim("events", String.format(
                        "{\"type\":\"%s\",\"sub\":\"%s\",\"event_time\":%d}", type, sub, now.toEpochMilli()))
                .signWith(KEY_PAIR.getPrivate(), Jwts.SIG.RS256)
                .compact();
    }

    /** 다른 키로 서명한 알림 → 검증 실패 */
    public static String notificationSignedByOtherKey(String type, String sub) {
        return Jwts.builder()
                .header().keyId(KID).and()
                .issuer(ISSUER)
                .audience().add(CLIENT_ID).and()
                .issuedAt(new Date())
                .claim("events", String.format("{\"type\":\"%s\",\"sub\":\"%s\"}", type, sub))
                .signWith(OTHER_KEY_PAIR.getPrivate(), Jwts.SIG.RS256)
                .compact();
    }

    private static byte[] unsigned(byte[] bytes) {
        if (bytes.length > 1 && bytes[0] == 0) {
            byte[] trimmed = new byte[bytes.length - 1];
            System.arraycopy(bytes, 1, trimmed, 0, trimmed.length);
            return trimmed;
        }
        return bytes;
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
