package com.Hamalog.security.oauth2;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.Hamalog.domain.member.Member;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.security.LoginClient;
import com.Hamalog.security.filter.TrustedProxyService;
import com.Hamalog.security.jwt.JwtTokenProvider;
import com.Hamalog.service.auth.LoginSessionService;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.user.OAuth2User;

@ExtendWith(MockitoExtension.class)
@DisplayName("OAuth2 Authentication Success Handler Tests")
class OAuth2AuthenticationSuccessHandlerTest {

    @Mock
    private JwtTokenProvider jwtTokenProvider;

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private LoginSessionService loginSessionService;

    @Mock
    private TrustedProxyService trustedProxyService;

    @Mock
    private HttpServletRequest request;

    @Mock
    private HttpServletResponse response;

    @Mock
    private Authentication authentication;

    @Mock
    private OAuth2User oAuth2User;

    private OAuth2AuthenticationSuccessHandler handler;
    private final String validRedirectUri = "http://localhost:3000/oauth/kakao";
    private final String allowedOrigins = "http://localhost:3000";
    private final String testToken = "test-jwt-token";
    private static final String WEB_SID = "web-session-id";

    @BeforeEach
    void setUp() {
        // Constructor will be created in individual tests to avoid unnecessary stubbing
    }

    /** 웹 로그인도 refresh token 없는 세션을 만든다 */
    private void stubWebSession(Member member) {
        when(trustedProxyService.resolveClientIp(request)).thenReturn(java.util.Optional.of("127.0.0.1"));
        when(loginSessionService.startSession(eq(member), any(LoginClient.class), eq(false)))
                .thenReturn(new LoginSessionService.IssuedSession(WEB_SID, null));
    }

    private Member buildMember(String loginId) {
        return Member.builder()
                .memberId(1L)
                .loginId(loginId)
                .build();
    }

    @Test
    @DisplayName("유효한 redirect URI로 생성자 호출 시 성공")
    void constructor_ValidRedirectUri_Success() {
        // given & when & then
        assertDoesNotThrow(() -> 
            new OAuth2AuthenticationSuccessHandler(jwtTokenProvider, memberRepository, loginSessionService, trustedProxyService, "http://localhost:3000/oauth/kakao", allowedOrigins)
        );
    }

    @Test
    @DisplayName("로컬호스트 IP로 생성자 호출 시 성공")
    void constructor_LocalhostIp_Success() {
        // given & when & then
        assertDoesNotThrow(() -> 
            new OAuth2AuthenticationSuccessHandler(jwtTokenProvider, memberRepository, loginSessionService, trustedProxyService, "http://127.0.0.1:3000/oauth/kakao", "http://127.0.0.1:3000")
        );
    }

    @Test
    @DisplayName("운영 서버 IP로 생성자 호출 시 성공")
    void constructor_ProductionServerIp_Success() {
        // given & when & then
        assertDoesNotThrow(() -> 
            new OAuth2AuthenticationSuccessHandler(jwtTokenProvider, memberRepository, loginSessionService, trustedProxyService, "http://112.72.248.195:3000/oauth/kakao", "http://112.72.248.195:3000")
        );
    }

    @Test
    @DisplayName("허용되지 않는 호스트로 생성자 호출 시 예외 발생")
    void constructor_InvalidHost_ThrowsException() {
        // given
        String invalidUri = "http://malicious-site.com/oauth/callback";

        // when & then
        IllegalStateException exception = assertThrows(IllegalStateException.class, () ->
            new OAuth2AuthenticationSuccessHandler(jwtTokenProvider, memberRepository, loginSessionService, trustedProxyService, invalidUri, allowedOrigins)
        );
        
        assertTrue(exception.getMessage().contains("Invalid OAuth2 redirect URI configured"));
    }

    @Test
    @DisplayName("잘못된 형식의 URI로 생성자 호출 시 예외 발생")
    void constructor_MalformedUri_ThrowsException() {
        // given
        String malformedUri = "not-a-valid-url";

        // when & then
        IllegalStateException exception = assertThrows(IllegalStateException.class, () ->
            new OAuth2AuthenticationSuccessHandler(jwtTokenProvider, memberRepository, loginSessionService, trustedProxyService, malformedUri, allowedOrigins)
        );
        
        assertTrue(exception.getMessage().contains("Invalid OAuth2 redirect URI configured"));
    }

    @Test
    @DisplayName("OAuth2User가 ID를 가지고 있을 때 인증 성공 처리")
    void onAuthenticationSuccess_OAuth2UserWithId_Success() throws IOException, ServletException {
        // given
        handler = new OAuth2AuthenticationSuccessHandler(jwtTokenProvider, memberRepository, loginSessionService, trustedProxyService, validRedirectUri, allowedOrigins);
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("id", 12345L);

        String loginId = "kakao_12345@oauth2.internal";
        Member member = buildMember(loginId);

        when(authentication.getPrincipal()).thenReturn(oAuth2User);
        when(oAuth2User.getAttributes()).thenReturn(attributes);
        when(memberRepository.findByLoginId(loginId)).thenReturn(java.util.Optional.of(member));
        stubWebSession(member);
        when(jwtTokenProvider.createAccessToken(loginId, member.getMemberId(), WEB_SID)).thenReturn(testToken);
        when(jwtTokenProvider.getAccessTokenValiditySeconds()).thenReturn(1800L);

        // when
        handler.onAuthenticationSuccess(request, response, authentication);

        // then: 쿠키 수명 = JWT 수명 (예전 3600초 고정 → 만료된 토큰이 쿠키에 30분 더 남던 문제)
        verify(jwtTokenProvider).createAccessToken(loginId, member.getMemberId(), WEB_SID);
        verify(response).addCookie(argThat(cookie ->
            cookie.getName().equals("auth_token") &&
            cookie.getValue().equals(testToken) &&
            cookie.isHttpOnly() &&
            cookie.getSecure() &&
            cookie.getPath().equals("/") &&
            cookie.getMaxAge() == 1800
        ));
        verify(response).setStatus(HttpServletResponse.SC_FOUND);
        verify(response).setHeader("Location", validRedirectUri);
    }

    @Test
    @DisplayName("OAuth2User가 ID를 가지지 않을 때 인증 성공 처리")
    void onAuthenticationSuccess_OAuth2UserWithoutId_Success() throws IOException, ServletException {
        // given
        handler = new OAuth2AuthenticationSuccessHandler(jwtTokenProvider, memberRepository, loginSessionService, trustedProxyService, validRedirectUri, allowedOrigins);

        Map<String, Object> attributes = new HashMap<>();
        String authName = "testuser";
        Member member = buildMember(authName);

        when(authentication.getPrincipal()).thenReturn(oAuth2User);
        when(oAuth2User.getAttributes()).thenReturn(attributes);
        when(authentication.getName()).thenReturn(authName);
        when(memberRepository.findByLoginId(authName)).thenReturn(java.util.Optional.of(member));
        stubWebSession(member);
        when(jwtTokenProvider.createAccessToken(authName, member.getMemberId(), WEB_SID)).thenReturn(testToken);

        // when
        handler.onAuthenticationSuccess(request, response, authentication);

        // then
        verify(jwtTokenProvider).createAccessToken(authName, member.getMemberId(), WEB_SID);
        verify(response).addCookie(any(Cookie.class));
        verify(response).setStatus(HttpServletResponse.SC_FOUND);
        verify(response).setHeader("Location", validRedirectUri);
    }

    @Test
    @DisplayName("OAuth2User가 null ID를 가질 때 인증 성공 처리")
    void onAuthenticationSuccess_OAuth2UserWithNullId_Success() throws IOException, ServletException {
        // given
        handler = new OAuth2AuthenticationSuccessHandler(jwtTokenProvider, memberRepository, loginSessionService, trustedProxyService, validRedirectUri, allowedOrigins);

        Map<String, Object> attributes = new HashMap<>();
        attributes.put("id", null);
        String authName = "testuser";
        Member member = buildMember(authName);

        when(authentication.getPrincipal()).thenReturn(oAuth2User);
        when(oAuth2User.getAttributes()).thenReturn(attributes);
        when(authentication.getName()).thenReturn(authName);
        when(memberRepository.findByLoginId(authName)).thenReturn(java.util.Optional.of(member));
        stubWebSession(member);
        when(jwtTokenProvider.createAccessToken(authName, member.getMemberId(), WEB_SID)).thenReturn(testToken);

        // when
        handler.onAuthenticationSuccess(request, response, authentication);

        // then
        verify(jwtTokenProvider).createAccessToken(authName, member.getMemberId(), WEB_SID);
        verify(response).addCookie(any(Cookie.class));
        verify(response).setStatus(HttpServletResponse.SC_FOUND);
        verify(response).setHeader("Location", validRedirectUri);
    }

    @Test
    @DisplayName("OAuth2User가 아닌 Principal일 때 인증 성공 처리")
    void onAuthenticationSuccess_NonOAuth2UserPrincipal_Success() throws IOException, ServletException {
        // given
        handler = new OAuth2AuthenticationSuccessHandler(jwtTokenProvider, memberRepository, loginSessionService, trustedProxyService, validRedirectUri, allowedOrigins);

        String authName = "regularuser";
        Object nonOAuth2Principal = new Object();
        Member member = buildMember(authName);

        when(authentication.getPrincipal()).thenReturn(nonOAuth2Principal);
        when(authentication.getName()).thenReturn(authName);
        when(memberRepository.findByLoginId(authName)).thenReturn(java.util.Optional.of(member));
        stubWebSession(member);
        when(jwtTokenProvider.createAccessToken(authName, member.getMemberId(), WEB_SID)).thenReturn(testToken);

        // when
        handler.onAuthenticationSuccess(request, response, authentication);

        // then
        verify(jwtTokenProvider).createAccessToken(authName, member.getMemberId(), WEB_SID);
        verify(response).addCookie(any(Cookie.class));
        verify(response).setStatus(HttpServletResponse.SC_FOUND);
        verify(response).setHeader("Location", validRedirectUri);
    }

    @Test
    @DisplayName("Integer 타입의 Kakao ID 처리")
    void onAuthenticationSuccess_IntegerKakaoId_Success() throws IOException, ServletException {
        // given
        handler = new OAuth2AuthenticationSuccessHandler(jwtTokenProvider, memberRepository, loginSessionService, trustedProxyService, validRedirectUri, allowedOrigins);

        Map<String, Object> attributes = new HashMap<>();
        attributes.put("id", 98765);
        String loginId = "kakao_98765@oauth2.internal";
        Member member = buildMember(loginId);

        when(authentication.getPrincipal()).thenReturn(oAuth2User);
        when(oAuth2User.getAttributes()).thenReturn(attributes);
        when(memberRepository.findByLoginId(loginId)).thenReturn(java.util.Optional.of(member));
        stubWebSession(member);
        when(jwtTokenProvider.createAccessToken(loginId, member.getMemberId(), WEB_SID)).thenReturn(testToken);

        // when
        handler.onAuthenticationSuccess(request, response, authentication);

        // then
        verify(jwtTokenProvider).createAccessToken(loginId, member.getMemberId(), WEB_SID);
        verify(response).addCookie(any(Cookie.class));
        verify(response).setStatus(HttpServletResponse.SC_FOUND);
        verify(response).setHeader("Location", validRedirectUri);
    }

    @Test
    @DisplayName("쿠키 속성이 올바르게 설정되는지 확인")
    void onAuthenticationSuccess_CookiePropertiesSetCorrectly() throws IOException, ServletException {
        // given
        handler = new OAuth2AuthenticationSuccessHandler(jwtTokenProvider, memberRepository, loginSessionService, trustedProxyService, validRedirectUri, allowedOrigins);
        String loginId = "kakao_12345@oauth2.internal";
        Member member = buildMember(loginId);

        when(authentication.getPrincipal()).thenReturn(oAuth2User);
        when(oAuth2User.getAttributes()).thenReturn(Map.of("id", 12345L));
        when(memberRepository.findByLoginId(loginId)).thenReturn(java.util.Optional.of(member));
        stubWebSession(member);
        when(jwtTokenProvider.createAccessToken(loginId, member.getMemberId(), WEB_SID)).thenReturn(testToken);
        when(jwtTokenProvider.getAccessTokenValiditySeconds()).thenReturn(1800L);

        // when
        handler.onAuthenticationSuccess(request, response, authentication);

        // then
        verify(response).addCookie(argThat(cookie -> {
            assertEquals("auth_token", cookie.getName());
            assertEquals(testToken, cookie.getValue());
            assertTrue(cookie.isHttpOnly());
            assertTrue(cookie.getSecure());
            assertEquals("/", cookie.getPath());
            assertEquals(1800, cookie.getMaxAge());
            return true;
        }));
    }

    @Test
    @DisplayName("응답 상태와 헤더가 올바르게 설정되는지 확인")
    void onAuthenticationSuccess_ResponseStatusAndHeaderSetCorrectly() throws IOException, ServletException {
        // given
        handler = new OAuth2AuthenticationSuccessHandler(jwtTokenProvider, memberRepository, loginSessionService, trustedProxyService, validRedirectUri, allowedOrigins);
        String loginId = "kakao_12345@oauth2.internal";
        Member member = buildMember(loginId);

        when(authentication.getPrincipal()).thenReturn(oAuth2User);
        when(oAuth2User.getAttributes()).thenReturn(Map.of("id", 12345L));
        when(memberRepository.findByLoginId(loginId)).thenReturn(java.util.Optional.of(member));
        stubWebSession(member);
        when(jwtTokenProvider.createAccessToken(loginId, member.getMemberId(), WEB_SID)).thenReturn(testToken);

        // when
        handler.onAuthenticationSuccess(request, response, authentication);

        // then
        verify(response).setStatus(HttpServletResponse.SC_FOUND);
        verify(response).setHeader("Location", validRedirectUri);
    }

    @Test
    @DisplayName("탈퇴 유예 중인 카카오 회원의 웹 로그인은 세션·쿠키 없이 403 ACCOUNT_DELETION_SCHEDULED")
    void onAuthenticationSuccess_DeletionScheduled_Forbidden() throws Exception {
        OAuth2AuthenticationSuccessHandler successHandler = new OAuth2AuthenticationSuccessHandler(
                jwtTokenProvider, memberRepository, loginSessionService, trustedProxyService, validRedirectUri, allowedOrigins);
        Member member = buildMember("kakao_5@oauth2.internal");
        member.scheduleDeletion(java.time.LocalDateTime.of(2026, 11, 1, 0, 0), 30);
        when(authentication.getPrincipal()).thenReturn(oAuth2User);
        when(oAuth2User.getAttributes()).thenReturn(java.util.Map.of("id", 5L));
        when(memberRepository.findByLoginId("kakao_5@oauth2.internal")).thenReturn(java.util.Optional.of(member));
        java.io.StringWriter body = new java.io.StringWriter();
        when(response.getWriter()).thenReturn(new java.io.PrintWriter(body));
        when(request.getRequestURI()).thenReturn("/login/oauth2/code/kakao");

        successHandler.onAuthenticationSuccess(request, response, authentication);

        verify(response).setStatus(403);
        org.assertj.core.api.Assertions.assertThat(body.toString())
                .contains("ACCOUNT_DELETION_SCHEDULED").contains("2026-12-01T00:00:00");
        verify(loginSessionService, never()).startSession(any(), any(), anyBoolean());
        verify(response, never()).addCookie(any());
    }
}
