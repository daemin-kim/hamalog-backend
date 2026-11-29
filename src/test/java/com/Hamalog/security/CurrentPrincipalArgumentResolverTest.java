package com.Hamalog.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.annotation.CurrentMemberId;
import com.Hamalog.security.annotation.CurrentSessionId;
import com.Hamalog.support.TestPrincipals;
import java.lang.reflect.Method;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.ServletWebRequest;

@DisplayName("CurrentPrincipalArgumentResolver 테스트")
class CurrentPrincipalArgumentResolverTest {

    private final CurrentPrincipalArgumentResolver resolver = new CurrentPrincipalArgumentResolver();
    private final NativeWebRequest webRequest = new ServletWebRequest(new MockHttpServletRequest());

    @SuppressWarnings("unused")
    static class Handlers {
        void memberId(@CurrentMemberId Long memberId) {}

        void sessionId(@CurrentSessionId String sessionId) {}

        void plain(Long memberId) {}

        void wrongMemberIdType(@CurrentMemberId String memberId) {}

        void wrongSessionIdType(@CurrentSessionId Long sessionId) {}
    }

    private static MethodParameter param(String methodName, Class<?> type) throws NoSuchMethodException {
        Method method = Handlers.class.getDeclaredMethod(methodName, type);
        return new MethodParameter(method, 0);
    }

    private Object resolve(String methodName, Class<?> type) throws Exception {
        return resolver.resolveArgument(param(methodName, type), null, webRequest, null);
    }

    @AfterEach
    void tearDown() {
        TestPrincipals.signOut();
    }

    @Nested
    @DisplayName("지원하는 인자")
    class Supports {

        @Test
        @DisplayName("@CurrentMemberId · @CurrentSessionId 가 붙은 인자만 맡는다")
        void onlyAnnotatedParameters() throws Exception {
            assertThat(resolver.supportsParameter(param("memberId", Long.class))).isTrue();
            assertThat(resolver.supportsParameter(param("sessionId", String.class))).isTrue();
            assertThat(resolver.supportsParameter(param("plain", Long.class))).isFalse();
        }
    }

    @Nested
    @DisplayName("인증된 회원")
    class Authenticated {

        @Test
        @DisplayName("성공: 인증 주체의 회원 ID 와 세션 ID 를 넣는다")
        void resolvesMemberIdAndSessionId() throws Exception {
            // given
            TestPrincipals.signIn(TestPrincipals.principal(42L, "hama@example.com", "sid-42"));

            // when & then
            assertThat(resolve("memberId", Long.class)).isEqualTo(42L);
            assertThat(resolve("sessionId", String.class)).isEqualTo("sid-42");
        }

        @Test
        @DisplayName("성공: 세션 도입 전 토큰이면 세션 ID 는 null")
        void sessionIdMayBeNull() throws Exception {
            // given
            TestPrincipals.signIn(TestPrincipals.principal(42L, "hama@example.com", null));

            // when & then
            assertThat(resolve("sessionId", String.class)).isNull();
        }
    }

    @Nested
    @DisplayName("인증 주체가 없거나 다른 종류")
    class Unauthenticated {

        @Test
        @DisplayName("실패: 인증 정보가 없으면 401 UNAUTHORIZED")
        void noAuthentication() {
            assertThatThrownBy(() -> resolve("memberId", Long.class))
                    .isInstanceOf(CustomException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.UNAUTHORIZED);
            assertThatThrownBy(() -> resolve("sessionId", String.class))
                    .isInstanceOf(CustomException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.UNAUTHORIZED);
        }

        @Test
        @DisplayName("실패: 익명 사용자면 401 UNAUTHORIZED")
        void anonymous() {
            // given
            SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                    "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));

            // when & then
            assertThatThrownBy(() -> resolve("memberId", Long.class))
                    .isInstanceOf(CustomException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.UNAUTHORIZED);
        }

        @Test
        @DisplayName("실패: CustomUserDetails 가 아닌 주체(회원 ID 를 모름)면 401 UNAUTHORIZED")
        void otherPrincipalType() {
            // given
            User user = new User("hama@example.com", "pw", AuthorityUtils.NO_AUTHORITIES);
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));

            // when & then
            assertThatThrownBy(() -> resolve("memberId", Long.class))
                    .isInstanceOf(CustomException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.UNAUTHORIZED);
        }

        @Test
        @DisplayName("실패: 회원 ID 가 없는 주체면 401 UNAUTHORIZED")
        void principalWithoutMemberId() {
            // given
            TestPrincipals.signIn(TestPrincipals.principal(null, "hama@example.com", "sid"));

            // when & then
            assertThatThrownBy(() -> resolve("memberId", Long.class))
                    .isInstanceOf(CustomException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.UNAUTHORIZED);
        }
    }

    @Nested
    @DisplayName("잘못 붙인 어노테이션")
    class Misuse {

        @Test
        @DisplayName("실패: 타입이 맞지 않으면 IllegalStateException (설정 실수를 바로 드러냄)")
        void wrongParameterType() {
            // given
            TestPrincipals.signIn(1L);

            // when & then
            assertThatThrownBy(() -> resolve("wrongMemberIdType", String.class))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("@CurrentMemberId");
            assertThatThrownBy(() -> resolve("wrongSessionIdType", Long.class))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("@CurrentSessionId");
        }
    }
}
