package com.Hamalog.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.Hamalog.security.encryption.DataEncryptionUtil;
import com.Hamalog.security.jwt.JwtTokenProvider;
import com.Hamalog.security.jwt.RevokedSessionRegistry;
import com.Hamalog.security.jwt.TokenBlacklistService;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

@DisplayName("공개된 개발용 키·자리표시자는 local·test 밖에서 쓸 수 없다")
class KnownDevelopmentKeysTest {

    /** 예전 application.properties 기본값 (지금은 application-local.properties 에만 있다) */
    private static final String OLD_DEFAULT_JWT_SECRET = "MDEyMzQ1Njc4OUFCQ0RFRjAxMjM0NTY3ODlBQkNERUY=";
    private static final String OLD_DEFAULT_ENCRYPTION_KEY = "QUJDREVGMDEyMzQ1Njc4OUFCQ0RFRjAxMjM0NTY3ODk=";
    /** openssl rand -base64 32 로 만든 것 같은 새 키 */
    private static final String FRESH_KEY = "q3P9mJx0r8kV2bL7cY5wN1tH6sD4fG8aZ0eU2iO9pQ4=";

    private static MockEnvironment profiles(String... profiles) {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles(profiles);
        return environment;
    }

    @ParameterizedTest
    @ValueSource(strings = {OLD_DEFAULT_JWT_SECRET, OLD_DEFAULT_ENCRYPTION_KEY, "<GENERATE_JWT_SECRET>",
            "change_me", "your-secret-key", " " + OLD_DEFAULT_JWT_SECRET + " "})
    @DisplayName("공개된 키와 자리표시자를 알아본다")
    void detects(String key) {
        assertThat(KnownDevelopmentKeys.isKnownOrPlaceholder(key)).isTrue();
    }

    @Test
    @DisplayName("새로 만든 키·빈 값은 공개 키가 아니다, local·test(prod 제외)만 개발 프로필")
    void freshKeyAndProfiles() {
        assertThat(KnownDevelopmentKeys.isKnownOrPlaceholder(FRESH_KEY)).isFalse();
        assertThat(KnownDevelopmentKeys.isKnownOrPlaceholder(null)).isFalse();
        assertThat(KnownDevelopmentKeys.isDevelopmentProfile(profiles("local"))).isTrue();
        assertThat(KnownDevelopmentKeys.isDevelopmentProfile(profiles("test"))).isTrue();
        assertThat(KnownDevelopmentKeys.isDevelopmentProfile(profiles("local", "prod"))).isFalse();
        assertThat(KnownDevelopmentKeys.isDevelopmentProfile(profiles("dev"))).isFalse();
        assertThat(KnownDevelopmentKeys.isDevelopmentProfile(profiles())).isFalse();
    }

    @Nested
    @DisplayName("JWT 서명 키")
    class Jwt {

        private void init(String secret, MockEnvironment environment) throws Throwable {
            JwtTokenProvider provider = new JwtTokenProvider(secret, 3_600_000, "hamalog",
                    mock(TokenBlacklistService.class), mock(RevokedSessionRegistry.class), environment);
            Method init = JwtTokenProvider.class.getDeclaredMethod("init");
            init.setAccessible(true);
            try {
                init.invoke(provider);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }

        @ParameterizedTest
        @ValueSource(strings = {"dev", "prod", "staging"})
        @DisplayName("예전 기본 키로 dev·prod·프로필 없음에서 기동하면 멈춘다")
        void rejectedOutsideLocalTest(String profile) {
            assertThatThrownBy(() -> init(OLD_DEFAULT_JWT_SECRET, profiles(profile)))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("공개된 개발용 키");
            assertThatThrownBy(() -> init(OLD_DEFAULT_JWT_SECRET, profiles()))
                    .isInstanceOf(IllegalStateException.class);
        }

        @Test
        @DisplayName("local·test 에서는 개발 키로, 어디서든 새 키로 기동한다")
        void allowed() {
            assertThatCode(() -> init(OLD_DEFAULT_JWT_SECRET, profiles("local"))).doesNotThrowAnyException();
            assertThatCode(() -> init(FRESH_KEY, profiles("prod"))).doesNotThrowAnyException();
        }
    }

    @Nested
    @DisplayName("개인정보 암호화 키")
    class Encryption {

        @Test
        @DisplayName("예전 기본 키로 local·test 밖에서 기동하면 멈추고, local 과 새 키는 된다")
        void rejectedOutsideLocalTest() {
            assertThatThrownBy(() -> new DataEncryptionUtil(OLD_DEFAULT_ENCRYPTION_KEY, profiles("prod")))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("HAMALOG_ENCRYPTION_KEY");
            assertThatThrownBy(() -> new DataEncryptionUtil("<GENERATE_ENCRYPTION_KEY>", profiles()))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("공개된 개발용 키");
            assertThatCode(() -> new DataEncryptionUtil(OLD_DEFAULT_ENCRYPTION_KEY, profiles("local")))
                    .doesNotThrowAnyException();
            assertThatCode(() -> new DataEncryptionUtil(FRESH_KEY, profiles("prod"))).doesNotThrowAnyException();
        }
    }
}
