package com.Hamalog.security.consent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.Hamalog.config.TermsProperties;
import com.Hamalog.domain.member.Member;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.CustomUserDetails;
import com.Hamalog.service.auth.MemberConsentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@DisplayName("약관 미동의 회원의 건강 기록 쓰기 차단 (G3)")
class TermsConsentInterceptorTest {

    private final MemberConsentService memberConsentService = mock(MemberConsentService.class);
    private TermsConsentCache cache;
    private TermsConsentInterceptor interceptor;

    @BeforeEach
    void setUp() {
        TermsProperties properties = new TermsProperties();
        properties.setVersion("v1");
        cache = new TermsConsentCache(properties);
        interceptor = new TermsConsentInterceptor(cache, memberConsentService);
        Member member = Member.builder().memberId(7L).loginId("kakao_7@oauth2.internal").build();
        CustomUserDetails principal = new CustomUserDetails(member);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private boolean handle(String method, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        return interceptor.preHandle(request, new MockHttpServletResponse(), new Object());
    }

    @ParameterizedTest(name = "{0} {1} → 막음={2}")
    @CsvSource({
        "POST, /mood-diary, true",
        "PUT, /mood-diary/3, true",
        "POST, /medication-schedule, true",
        "POST, /medication-schedule/5/times, true",
        "PUT, /medication-schedule/5/group, true",
        "PATCH, /medication-schedule/5/active, true",
        "PUT, /medication-time/9, true",
        "POST, /medication-record/batch, true",
        "PUT, /medication-doses/1/2/2026-11-29, true",
        "POST, /medication-group, true",
        "POST, /side-effect/record, true",
        "POST, /sleep-record, true",
        "GET, /mood-diary/list/7, false",
        "GET, /medication-doses, false",
        "DELETE, /mood-diary/3, false",
        "POST, /member/terms, false",
        "PUT, /member/profile, false",
        "POST, /auth/logout, false",
        "PUT, /notification/settings, false",
        "POST, /mood-diaryx, false",
    })
    void protectedPaths(String method, String path, boolean expected) {
        assertThat(HealthDataWritePaths.isProtected(method, path)).isEqualTo(expected);
    }

    @Test
    @DisplayName("미동의 회원의 건강 기록 쓰기는 403 TERMS_CONSENT_REQUIRED")
    void blocksWithoutConsent() {
        when(memberConsentService.isTermsConsentRequired(7L)).thenReturn(true);

        assertThatThrownBy(() -> handle("POST", "/mood-diary"))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TERMS_CONSENT_REQUIRED);
        // 조회는 그대로 통과 (DB 도 보지 않음)
        assertThat(handle("GET", "/mood-diary/list/7")).isTrue();
        verify(memberConsentService, times(1)).isTermsConsentRequired(7L);
    }

    @Test
    @DisplayName("동의한 회원은 한 번 DB 로 확인한 뒤 캐시로 통과한다")
    void cachesAgreedMembers() {
        when(memberConsentService.isTermsConsentRequired(7L)).thenReturn(false);

        assertThat(handle("POST", "/mood-diary")).isTrue();
        assertThat(handle("POST", "/sleep-record")).isTrue();
        assertThat(handle("PUT", "/medication-schedule/1")).isTrue();

        verify(memberConsentService, times(1)).isTermsConsentRequired(7L);
    }

    @Test
    @DisplayName("미동의 상태는 캐시하지 않는다 — 동의하면 바로 풀린다")
    void unblocksRightAfterConsent() {
        when(memberConsentService.isTermsConsentRequired(7L)).thenReturn(true);
        assertThatThrownBy(() -> handle("POST", "/mood-diary")).isInstanceOf(CustomException.class);

        cache.markAgreedAfterCommit(7L);

        assertThat(handle("POST", "/mood-diary")).isTrue();
    }

    @Test
    @DisplayName("인증되지 않은 요청은 시큐리티에 맡긴다")
    void anonymousPassesThrough() {
        SecurityContextHolder.clearContext();
        assertThat(handle("POST", "/mood-diary")).isTrue();
        verifyNoInteractions(memberConsentService);
    }
}
