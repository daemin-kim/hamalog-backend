package com.Hamalog.service.oauth2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.Hamalog.config.GoogleLoginProperties;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.service.oauth2.GooglePublicKeyClient.GooglePublicKeys;
import io.jsonwebtoken.Jwts;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("Google ID 토큰 검증 테스트 (테스트용 RSA 키)")
class GoogleIdTokenVerifierTest {

    private static final String SUB = "109876543210987654321";
    private static final String EMAIL = "hama@gmail.com";

    @Mock
    private GooglePublicKeyClient publicKeyClient;

    private GoogleLoginProperties properties;
    private AtomicReference<Instant> now;
    private GoogleIdTokenVerifier verifier;

    @BeforeEach
    void setUp() {
        properties = new GoogleLoginProperties();
        properties.setClientIds(List.of(GoogleTestTokens.CLIENT_ID, " test-ios.apps.googleusercontent.com "));
        now = new AtomicReference<>(Instant.now());
        Clock clock = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(ZoneId zone) { return this; }
            @Override public Instant instant() { return now.get(); }
        };
        verifier = new GoogleIdTokenVerifier(publicKeyClient, properties, clock);
    }

    private void assertInvalid(String token) {
        assertThatThrownBy(() -> verifier.verify(token))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.GOOGLE_TOKEN_INVALID);
    }

    @Nested
    @DisplayName("클레임 검증")
    class Claims {

        @BeforeEach
        void keys() {
            given(publicKeyClient.fetchPublicKeys()).willReturn(GoogleTestTokens.jwks());
        }

        @Test
        @DisplayName("성공: 서명·iss·aud·exp·iat·email_verified 가 맞으면 sub·email·name 을 꺼낸다")
        void valid() {
            GoogleIdentity identity = verifier.verify(GoogleTestTokens.idToken(SUB, EMAIL, "김하마"));

            assertThat(identity).isEqualTo(new GoogleIdentity(SUB, EMAIL, "김하마"));
        }

        @ParameterizedTest
        @ValueSource(strings = {"accounts.google.com", "https://accounts.google.com"})
        @DisplayName("성공: iss 는 accounts.google.com · https://accounts.google.com 둘 다 받는다")
        void bothIssuers(String issuer) {
            String token = GoogleTestTokens.builder(SUB, EMAIL, null).issuer(issuer).compact();

            assertThat(verifier.verify(token).sub()).isEqualTo(SUB);
        }

        @Test
        @DisplayName("성공: 설정한 다른 클라이언트 ID(앞뒤 공백은 무시)도 aud 로 받는다, email_verified 가 문자열 \"true\" 여도 받는다")
        void otherConfiguredAudience() {
            String token = GoogleTestTokens.builder(SUB, EMAIL, null)
                    .audience().single("test-ios.apps.googleusercontent.com")
                    .claim("email_verified", "true")
                    .compact();

            assertThat(verifier.verify(token).email()).isEqualTo(EMAIL);
        }

        @Test
        @DisplayName("실패: 다른 앱의 aud, 우리 aud 와 다른 aud 가 섞인 토큰은 GOOGLE_TOKEN_INVALID")
        void wrongAudience() {
            assertInvalid(GoogleTestTokens.builder(SUB, EMAIL, null)
                    .audience().single("other-app.apps.googleusercontent.com").compact());
            assertInvalid(GoogleTestTokens.builder(SUB, EMAIL, null)
                    .audience().add("other-app.apps.googleusercontent.com").and().compact());
        }

        @ParameterizedTest
        @ValueSource(strings = {"https://evil.example.com", "accounts.google.com.evil.com", "http://accounts.google.com"})
        @DisplayName("실패: 다른 iss 는 GOOGLE_TOKEN_INVALID")
        void wrongIssuer(String issuer) {
            assertInvalid(GoogleTestTokens.builder(SUB, EMAIL, null).issuer(issuer).compact());
        }

        @Test
        @DisplayName("실패: 만료(허용 오차 60초 넘음)는 GOOGLE_TOKEN_INVALID, 허용 오차 안은 통과")
        void expired() {
            String token = GoogleTestTokens.builder(SUB, EMAIL, null, now.get().minusSeconds(3600)).compact();

            now.set(now.get().plusSeconds(30));
            assertThat(verifier.verify(token).sub()).isEqualTo(SUB);
            now.set(now.get().plusSeconds(60));
            assertInvalid(token);
        }

        @Test
        @DisplayName("실패: exp 없음, iat 없음, iat 가 미래(허용 오차 넘음)면 GOOGLE_TOKEN_INVALID")
        void missingOrFutureTimes() {
            Date issuedAt = Date.from(now.get());
            assertInvalid(Jwts.builder().header().keyId(GoogleTestTokens.KID).and()
                    .issuer(GoogleTestTokens.ISSUER).audience().add(GoogleTestTokens.CLIENT_ID).and()
                    .subject(SUB).issuedAt(issuedAt).claim("email", EMAIL).claim("email_verified", true)
                    .signWith(GoogleTestTokens.privateKey(), Jwts.SIG.RS256).compact());
            assertInvalid(GoogleTestTokens.builder(SUB, EMAIL, null).issuedAt(null).compact());
            assertInvalid(GoogleTestTokens.builder(SUB, EMAIL, null, now.get().plusSeconds(120)).compact());
        }

        @Test
        @DisplayName("실패: email_verified 가 false·없음이면 GOOGLE_TOKEN_INVALID")
        void unverifiedEmail() {
            assertInvalid(GoogleTestTokens.builder(SUB, EMAIL, null).claim("email_verified", false).compact());
            assertInvalid(GoogleTestTokens.builder(SUB, null, null).compact());
        }

        @Test
        @DisplayName("실패: sub 없음은 GOOGLE_TOKEN_INVALID")
        void missingSubject() {
            assertInvalid(GoogleTestTokens.builder(null, EMAIL, null).compact());
        }

        @Test
        @DisplayName("실패: 다른 키로 서명(같은 kid), RS256 이 아닌 알고리즘, kid 없음은 GOOGLE_TOKEN_INVALID")
        void signatureAndHeader() {
            assertInvalid(GoogleTestTokens.builder(SUB, EMAIL, null)
                    .signWith(GoogleTestTokens.otherPrivateKey(), Jwts.SIG.RS256).compact());
            assertInvalid(GoogleTestTokens.builder(SUB, EMAIL, null)
                    .signWith(GoogleTestTokens.privateKey(), Jwts.SIG.RS512).compact());
            assertInvalid(GoogleTestTokens.builder(SUB, EMAIL, null).header().keyId(null).and().compact());
            assertInvalid("not-a-jwt");
        }
    }

    @Test
    @DisplayName("클라이언트 ID 가 없으면(빈 값·공백만) 토큰을 보지 않고 503 GOOGLE_LOGIN_NOT_CONFIGURED, 공개키도 받지 않는다")
    void notConfigured() {
        properties.setClientIds(List.of(" ", ""));

        assertThatThrownBy(() -> verifier.verify(GoogleTestTokens.idToken(SUB, EMAIL, null)))
                .extracting("errorCode").isEqualTo(ErrorCode.GOOGLE_LOGIN_NOT_CONFIGURED);
        verify(publicKeyClient, never()).fetchPublicKeys();
    }

    @Nested
    @DisplayName("공개키 캐시")
    class KeyCache {

        @Test
        @DisplayName("max-age 동안은 다시 받지 않고, 지나면 다시 받는다")
        void cachesForMaxAge() {
            given(publicKeyClient.fetchPublicKeys()).willReturn(
                    new GooglePublicKeys(Map.of(GoogleTestTokens.KID, GoogleTestTokens.publicKey()),
                            Optional.of(Duration.ofMinutes(10))));

            verifier.verify(GoogleTestTokens.idToken(SUB, EMAIL, null));
            now.set(now.get().plus(Duration.ofMinutes(9)));
            verifier.verify(GoogleTestTokens.builder(SUB, EMAIL, null, now.get()).compact());
            verify(publicKeyClient, times(1)).fetchPublicKeys();

            now.set(now.get().plus(Duration.ofMinutes(2)));
            verifier.verify(GoogleTestTokens.builder(SUB, EMAIL, null, now.get()).compact());
            verify(publicKeyClient, times(2)).fetchPublicKeys();
        }

        @Test
        @DisplayName("max-age 가 없으면 keys-cache-fallback-seconds, 0(no-cache)이어도 최소 1분은 캐시한다")
        void fallbackAndMinimumTtl() {
            properties.setKeysCacheFallbackSeconds(300);
            given(publicKeyClient.fetchPublicKeys()).willReturn(
                    new GooglePublicKeys(Map.of(GoogleTestTokens.KID, GoogleTestTokens.publicKey()), Optional.empty()),
                    new GooglePublicKeys(Map.of(GoogleTestTokens.KID, GoogleTestTokens.publicKey()),
                            Optional.of(Duration.ZERO)));

            verifier.verify(GoogleTestTokens.idToken(SUB, EMAIL, null));
            now.set(now.get().plus(Duration.ofSeconds(299)));
            verifier.verify(GoogleTestTokens.builder(SUB, EMAIL, null, now.get()).compact());
            verify(publicKeyClient, times(1)).fetchPublicKeys();

            now.set(now.get().plus(Duration.ofSeconds(2)));
            verifier.verify(GoogleTestTokens.builder(SUB, EMAIL, null, now.get()).compact());
            verify(publicKeyClient, times(2)).fetchPublicKeys();
            now.set(now.get().plus(Duration.ofSeconds(59)));
            verifier.verify(GoogleTestTokens.builder(SUB, EMAIL, null, now.get()).compact());
            verify(publicKeyClient, times(2)).fetchPublicKeys();
        }

        @Test
        @DisplayName("모르는 kid 는 캐시가 살아 있어도 한 번 다시 받아 검증한다 (키 교체). 1분 안에 또 모르는 kid 면 다시 받지 않고 거부")
        void unknownKidRefetchesOnce() {
            given(publicKeyClient.fetchPublicKeys())
                    .willReturn(GoogleTestTokens.jwks(), GoogleTestTokens.rotatedJwks());
            verifier.verify(GoogleTestTokens.idToken(SUB, EMAIL, null));

            now.set(now.get().plus(Duration.ofMinutes(2)));
            String rotated = GoogleTestTokens.builder(SUB, EMAIL, null, now.get())
                    .header().keyId(GoogleTestTokens.OTHER_KID).and()
                    .signWith(GoogleTestTokens.otherPrivateKey(), Jwts.SIG.RS256).compact();
            assertThat(verifier.verify(rotated).sub()).isEqualTo(SUB);
            verify(publicKeyClient, times(2)).fetchPublicKeys();

            String unknown = GoogleTestTokens.builder(SUB, EMAIL, null, now.get())
                    .header().keyId("never-published").and().compact();
            assertInvalid(unknown);
            verify(publicKeyClient, times(2)).fetchPublicKeys();
        }

        @Test
        @DisplayName("공개키 조회 실패는 그대로 (GOOGLE_API_ERROR)")
        void fetchFailure() {
            given(publicKeyClient.fetchPublicKeys()).willThrow(new CustomException(ErrorCode.GOOGLE_API_ERROR));

            assertThatThrownBy(() -> verifier.verify(GoogleTestTokens.idToken(SUB, EMAIL, null)))
                    .extracting("errorCode").isEqualTo(ErrorCode.GOOGLE_API_ERROR);
        }
    }
}
