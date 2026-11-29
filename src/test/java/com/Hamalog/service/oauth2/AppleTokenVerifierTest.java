package com.Hamalog.service.oauth2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.Hamalog.config.AppleLoginProperties;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("Apple JWT 검증 테스트 (테스트용 RSA 키)")
class AppleTokenVerifierTest {

    private static final String SUB = "001234.0b1c2d3e4f5a6b7c8d9e0f1a2b3c4d5e.0123";

    @Mock
    private ApplePublicKeyClient publicKeyClient;

    private AppleLoginProperties properties;
    private AtomicReference<Instant> now;
    private AppleTokenVerifier verifier;

    @BeforeEach
    void setUp() {
        properties = new AppleLoginProperties();
        properties.setClientId(AppleTestTokens.CLIENT_ID);
        now = new AtomicReference<>(Instant.now());
        Clock clock = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return now.get(); }
        };
        verifier = new AppleTokenVerifier(publicKeyClient, properties, new ObjectMapper(), clock);
    }

    @Nested
    @DisplayName("identity token")
    class IdentityToken {

        @Test
        @DisplayName("성공: 서명·iss·aud·exp 가 맞으면 sub·email 을 꺼낸다")
        void valid() {
            given(publicKeyClient.fetchPublicKeys()).willReturn(AppleTestTokens.jwks());

            AppleIdentity identity = verifier.verifyIdentityToken(
                    AppleTestTokens.identityToken(SUB, "abc@privaterelay.appleid.com", AppleTestTokens.NONCE_HASH),
                    AppleTestTokens.NONCE);

            assertThat(identity.sub()).isEqualTo(SUB);
            assertThat(identity.email()).isEqualTo("abc@privaterelay.appleid.com");
            assertThat(identity.privateEmail()).isTrue();
        }

        @Test
        @DisplayName("실패: 다른 키로 서명되면 APPLE_TOKEN_INVALID")
        void wrongSignature() {
            given(publicKeyClient.fetchPublicKeys()).willReturn(AppleTestTokens.jwks());

            assertInvalid(() -> verifier.verifyIdentityToken(AppleTestTokens.identityTokenSignedByOtherKey(SUB), AppleTestTokens.NONCE));
        }

        @Test
        @DisplayName("실패: aud 가 우리 번들 ID 가 아니면 거부")
        void wrongAudience() {
            given(publicKeyClient.fetchPublicKeys()).willReturn(AppleTestTokens.jwks());
            String token = AppleTestTokens.identityTokenBuilder(SUB, null, AppleTestTokens.NONCE_HASH, AppleTestTokens.privateKey())
                    .claim("aud", "com.other.app")
                    .compact();

            assertInvalid(() -> verifier.verifyIdentityToken(token, AppleTestTokens.NONCE));
        }

        @Test
        @DisplayName("실패: iss 가 Apple 이 아니면 거부")
        void wrongIssuer() {
            given(publicKeyClient.fetchPublicKeys()).willReturn(AppleTestTokens.jwks());
            String token = AppleTestTokens.identityTokenBuilder(SUB, null, AppleTestTokens.NONCE_HASH, AppleTestTokens.privateKey())
                    .issuer("https://evil.example.com")
                    .compact();

            assertInvalid(() -> verifier.verifyIdentityToken(token, AppleTestTokens.NONCE));
        }

        @Test
        @DisplayName("실패: 만료된 토큰은 거부 (허용 오차 60초 넘음)")
        void expired() {
            given(publicKeyClient.fetchPublicKeys()).willReturn(AppleTestTokens.jwks());
            String token = AppleTestTokens.identityToken(SUB, null, AppleTestTokens.NONCE_HASH); // exp = 발급 +600초
            now.set(Instant.now().plusSeconds(600 + 61));

            assertInvalid(() -> verifier.verifyIdentityToken(token, AppleTestTokens.NONCE));
        }

        @Test
        @DisplayName("nonce: 토큰의 클레임이 SHA-256(요청 원문) 이면 통과, 원문 그대로·다른 값·없음은 거부")
        void nonce() throws Exception {
            given(publicKeyClient.fetchPublicKeys()).willReturn(AppleTestTokens.jwks());
            String raw = "raw-nonce-123";
            String hashed = HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));

            assertThat(verifier.verifyIdentityToken(AppleTestTokens.identityToken(SUB, null, hashed), raw).sub())
                    .isEqualTo(SUB);
            assertThat(verifier.verifyIdentityToken(
                    AppleTestTokens.identityToken(SUB, null, hashed.toUpperCase()), raw).sub()).isEqualTo(SUB);
            // 토큰의 클레임을 그대로 보내는 것(토큰만 가로챈 사람도 할 수 있음)은 받지 않는다
            assertInvalid(() -> verifier.verifyIdentityToken(AppleTestTokens.identityToken(SUB, null, raw), raw));
            assertInvalid(() -> verifier.verifyIdentityToken(AppleTestTokens.identityToken(SUB, null, hashed), hashed));
            assertInvalid(() -> verifier.verifyIdentityToken(AppleTestTokens.identityToken(SUB, null, hashed), "other"));
            // 토큰에 nonce 가 없거나 요청에 nonce 가 없으면 거부 (필수)
            assertInvalid(() -> verifier.verifyIdentityToken(AppleTestTokens.identityToken(SUB, null, null), raw));
            assertInvalid(() -> verifier.verifyIdentityToken(AppleTestTokens.identityToken(SUB, null, hashed), null));
            assertInvalid(() -> verifier.verifyIdentityToken(AppleTestTokens.identityToken(SUB, null, hashed), " "));
        }

        @Test
        @DisplayName("실패: 서명 없는(alg=none) 토큰은 거부")
        void unsignedToken() {
            String unsigned = Jwts.builder().issuer(AppleTestTokens.ISSUER).subject(SUB)
                    .audience().add(AppleTestTokens.CLIENT_ID).and()
                    .expiration(new Date(System.currentTimeMillis() + 60_000)).compact();

            assertInvalid(() -> verifier.verifyIdentityToken(unsigned, AppleTestTokens.NONCE));
        }

        @Test
        @DisplayName("설정에 번들 ID 가 없으면 503 APPLE_LOGIN_NOT_CONFIGURED (검증 시도 없음)")
        void notConfigured() {
            properties.setClientId(" ");

            assertThatThrownBy(() -> verifier.verifyIdentityToken(AppleTestTokens.identityToken(SUB, null, AppleTestTokens.NONCE_HASH), AppleTestTokens.NONCE))
                    .extracting("errorCode").isEqualTo(ErrorCode.APPLE_LOGIN_NOT_CONFIGURED);
        }
    }

    @Nested
    @DisplayName("공개키 캐시")
    class KeyCache {

        @Test
        @DisplayName("한 번 받은 키는 캐시 시간 동안 다시 받지 않는다")
        void cached() {
            given(publicKeyClient.fetchPublicKeys()).willReturn(AppleTestTokens.jwks());

            verifier.verifyIdentityToken(AppleTestTokens.identityToken(SUB, null, AppleTestTokens.NONCE_HASH), AppleTestTokens.NONCE);
            verifier.verifyIdentityToken(AppleTestTokens.identityToken(SUB, null, AppleTestTokens.NONCE_HASH), AppleTestTokens.NONCE);

            verify(publicKeyClient, times(1)).fetchPublicKeys();
        }

        @Test
        @DisplayName("모르는 kid 가 오면(키 교체) 최소 간격이 지난 뒤 다시 받는다")
        void refreshOnUnknownKid() {
            PublicKey key = AppleTestTokens.publicKey();
            given(publicKeyClient.fetchPublicKeys())
                    .willReturn(Map.of("old-kid", key))
                    .willReturn(AppleTestTokens.jwks());
            String token = AppleTestTokens.identityToken(SUB, null, AppleTestTokens.NONCE_HASH);

            // 처음 받은 키 묶음에 kid 가 없음 → 거부 (바로 다시 받지는 않음)
            assertInvalid(() -> verifier.verifyIdentityToken(token, AppleTestTokens.NONCE));
            // 1분 뒤 → 다시 받아서 통과
            now.set(now.get().plusSeconds(61));
            assertThat(verifier.verifyIdentityToken(token, AppleTestTokens.NONCE).sub()).isEqualTo(SUB);
            verify(publicKeyClient, times(2)).fetchPublicKeys();
        }
    }

    @Nested
    @DisplayName("서버 간 알림")
    class Notification {

        @Test
        @DisplayName("성공: events(JSON 문자열)의 type·sub 를 꺼낸다")
        void valid() {
            given(publicKeyClient.fetchPublicKeys()).willReturn(AppleTestTokens.jwks());

            AppleNotificationEvent event = verifier.verifyNotification(
                    AppleTestTokens.notification(AppleNotificationEvent.CONSENT_REVOKED, SUB));

            assertThat(event.type()).isEqualTo("consent-revoked");
            assertThat(event.sub()).isEqualTo(SUB);
        }

        @Test
        @DisplayName("실패: 서명이 틀리면 APPLE_NOTIFICATION_INVALID")
        void wrongSignature() {
            given(publicKeyClient.fetchPublicKeys()).willReturn(AppleTestTokens.jwks());

            assertThatThrownBy(() -> verifier.verifyNotification(
                    AppleTestTokens.notificationSignedByOtherKey(AppleNotificationEvent.ACCOUNT_DELETE, SUB)))
                    .isInstanceOf(CustomException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.APPLE_NOTIFICATION_INVALID);
        }

        @Test
        @DisplayName("실패: JWT 가 아니면 APPLE_NOTIFICATION_INVALID")
        void notAJwt() {
            assertThatThrownBy(() -> verifier.verifyNotification("not-a-jwt"))
                    .extracting("errorCode").isEqualTo(ErrorCode.APPLE_NOTIFICATION_INVALID);
        }
    }

    private static void assertInvalid(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOf(CustomException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.APPLE_TOKEN_INVALID);
    }
}
