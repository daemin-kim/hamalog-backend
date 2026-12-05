package com.Hamalog.service.oauth2;

import com.Hamalog.service.oauth2.GooglePublicKeyClient.GooglePublicKeys;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 테스트용 RSA 키로 서명한 Google 형식 ID 토큰 (실제 Google 키·네트워크 없이 검증 흐름을 돌리기 위한 것)
 */
public final class GoogleTestTokens {

    public static final String KID = "google-test-kid-1";
    public static final String OTHER_KID = "google-test-kid-2";
    public static final String ISSUER = "https://accounts.google.com";
    /** application-test.properties 의 hamalog.oauth2.google.client-ids 첫 값 (웹 클라이언트) */
    public static final String CLIENT_ID = "test-web.apps.googleusercontent.com";

    private static final KeyPair KEY_PAIR = generate();
    private static final KeyPair OTHER_KEY_PAIR = generate();

    private GoogleTestTokens() {
    }

    public static PublicKey publicKey() {
        return KEY_PAIR.getPublic();
    }

    public static PrivateKey privateKey() {
        return KEY_PAIR.getPrivate();
    }

    public static PrivateKey otherPrivateKey() {
        return OTHER_KEY_PAIR.getPrivate();
    }

    /** GooglePublicKeyClient 가짜 응답 (KID 만, max-age 6시간) */
    public static GooglePublicKeys jwks() {
        return new GooglePublicKeys(Map.of(KID, KEY_PAIR.getPublic()), Optional.of(Duration.ofHours(6)));
    }

    /** 키를 바꾼 뒤의 JWKS (KID·OTHER_KID 둘 다) */
    public static GooglePublicKeys rotatedJwks() {
        return new GooglePublicKeys(Map.of(KID, KEY_PAIR.getPublic(), OTHER_KID, OTHER_KEY_PAIR.getPublic()),
                Optional.of(Duration.ofHours(6)));
    }

    /** 실제 JWKS 응답 JSON (RestTemplate 클라이언트 테스트용). 서명용이 아닌 키·RSA 가 아닌 키는 클라이언트가 버린다 */
    public static String jwksJson() {
        RSAPublicKey key = (RSAPublicKey) KEY_PAIR.getPublic();
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        String n = encoder.encodeToString(unsigned(key.getModulus().toByteArray()));
        String e = encoder.encodeToString(unsigned(key.getPublicExponent().toByteArray()));
        return String.format("""
                {"keys":[{"kty":"RSA","kid":"%s","use":"sig","alg":"RS256","n":"%s","e":"%s"},
                         {"kty":"RSA","kid":"enc-key","use":"enc","alg":"RSA-OAEP","n":"%s","e":"%s"},
                         {"kty":"EC","kid":"ignored","crv":"P-256","x":"AA","y":"AA"}]}
                """, KID, n, e, n, e);
    }

    /** Google sub 처럼 생긴 숫자 21자리 */
    public static String newSub() {
        return "1" + String.format("%020d", ThreadLocalRandom.current().nextLong(0, Long.MAX_VALUE));
    }

    /** 유효한 ID 토큰 */
    public static String idToken(String sub, String email, String name) {
        return builder(sub, email, name).compact();
    }

    /** 유효한 ID 토큰의 빌더 (테스트가 클레임·헤더·서명을 바꿔 쓴다). 발급 시각은 지금, 1시간 유효 */
    public static JwtBuilder builder(String sub, String email, String name) {
        return builder(sub, email, name, Instant.now());
    }

    public static JwtBuilder builder(String sub, String email, String name, Instant issuedAt) {
        JwtBuilder builder = Jwts.builder()
                .header().keyId(KID).and()
                .issuer(ISSUER)
                .audience().add(CLIENT_ID).and()
                .subject(sub)
                .claim("azp", CLIENT_ID)
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(issuedAt.plusSeconds(3600)))
                .signWith(KEY_PAIR.getPrivate(), Jwts.SIG.RS256);
        if (email != null) {
            builder.claim("email", email).claim("email_verified", true);
        }
        if (name != null) {
            builder.claim("name", name);
        }
        return builder;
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
