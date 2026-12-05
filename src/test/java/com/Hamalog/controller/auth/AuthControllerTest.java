package com.Hamalog.controller.auth;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.Hamalog.dto.auth.request.LoginRequest;
import com.Hamalog.dto.auth.request.SignupRequest;
import com.Hamalog.dto.auth.request.TermsAgreementFixtures;
import com.Hamalog.dto.auth.response.EmailCheckResponse;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.dto.auth.response.TokenRefreshResponse;
import com.Hamalog.handler.ExceptionHandlerUtils;
import com.Hamalog.handler.GlobalExceptionHandler;
import com.Hamalog.logging.StructuredLogger;
import com.Hamalog.security.RefreshTokenCookies;
import com.Hamalog.security.filter.TrustedProxyService;
import com.Hamalog.security.jwt.JwtTokenProvider;
import com.Hamalog.security.validation.InputValidationUtil;
import com.Hamalog.service.auth.AuthenticationService;
import com.Hamalog.service.auth.LoginSessionService;
import com.Hamalog.service.auth.MemberDeletionService;
import com.Hamalog.service.auth.MemberRegistrationService;
import com.Hamalog.support.TestPrincipals;
import jakarta.validation.Validation;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
@DisplayName("AuthController 테스트")
class AuthControllerTest {

    private MockMvc mockMvc;

    @Mock
    private MemberRegistrationService memberRegistrationService;

    @Mock
    private AuthenticationService authenticationService;

    @Mock
    private MemberDeletionService memberDeletionService;

    @Mock
    private LoginSessionService loginSessionService;

    @Mock
    private JwtTokenProvider jwtTokenProvider;

    @Mock
    private TrustedProxyService trustedProxyService;

    @Mock
    private StructuredLogger structuredLogger;

    @Mock
    private ExceptionHandlerUtils handlerUtils;

    @Mock
    private InputValidationUtil inputValidationUtil;

    /** 실제 쿠키 처리 (웹 앱이 아닌 요청은 예전과 같은 응답) */
    @Spy
    private RefreshTokenCookies refreshTokenCookies = new RefreshTokenCookies(
            "http://localhost:3000", 604_800_000L, true, new MockEnvironment(),
            Validation.buildDefaultValidatorFactory().getValidator());

    @InjectMocks
    private AuthController authController;

    private JsonMapper objectMapper;

    private SignupRequest signupRequest;
    private LoginRequest loginRequest;

    @AfterEach
    void signOut() {
        TestPrincipals.signOut();
    }

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builder().build();
        
        StringHttpMessageConverter stringConverter = new StringHttpMessageConverter(StandardCharsets.UTF_8);
        JacksonJsonHttpMessageConverter jsonConverter = new JacksonJsonHttpMessageConverter(objectMapper);
        
        mockMvc = MockMvcBuilders.standaloneSetup(authController)
                .setCustomArgumentResolvers(TestPrincipals.resolver())
                .setControllerAdvice(new GlobalExceptionHandler(structuredLogger, handlerUtils, trustedProxyService, inputValidationUtil, null))
                .setMessageConverters(stringConverter, jsonConverter)
                .defaultResponseCharacterEncoding(StandardCharsets.UTF_8)
                .build();
        
        signupRequest = new SignupRequest(
                "test@example.com",
                "Password123!",
                "테스트유저",
                "테스터",
                "01012345678",
                LocalDate.of(1990, 1, 1),
                TermsAgreementFixtures.requiredOnly()
        );

        loginRequest = new LoginRequest("test@example.com", "password123");
    }

    @Test
    @DisplayName("회원가입 성공 - 204 본문 없음")
    void signup_Success() throws Exception {
        // Given
        doNothing().when(memberRegistrationService).registerMember(any(SignupRequest.class));

        // When & Then
        mockMvc.perform(post("/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(signupRequest)))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        verify(memberRegistrationService).registerMember(any(SignupRequest.class));
    }

    @Test
    @DisplayName("회원가입 실패 - 유효하지 않은 요청")
    void signup_InvalidRequest() throws Exception {
        // Given - 빈 이메일로 유효하지 않은 요청 생성
        SignupRequest invalidRequest = new SignupRequest(
                "", // 빈 이메일
                "Password123!",
                "테스트유저",
                "테스터",
                "01012345678",
                LocalDate.of(1990, 1, 1),
                TermsAgreementFixtures.requiredOnly()
        );

        // When & Then
        mockMvc.perform(post("/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidRequest)))
                .andExpect(status().isBadRequest());

        verify(memberRegistrationService, never()).registerMember(any(SignupRequest.class));
    }

    @Test
    @DisplayName("이메일 가입 여부 확인 - 가입된 이메일이면 exists=true")
    void checkEmail_Exists() throws Exception {
        given(memberRegistrationService.checkLoginIdExists("test@example.com"))
                .willReturn(new EmailCheckResponse(true));

        mockMvc.perform(post("/auth/check-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"test@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exists").value(true));
    }

    @Test
    @DisplayName("이메일 가입 여부 확인 - 이메일 형식이 아니면 400")
    void checkEmail_InvalidFormat() throws Exception {
        mockMvc.perform(post("/auth/check-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"not-an-email\"}"))
                .andExpect(status().isBadRequest());

        verify(memberRegistrationService, never()).checkLoginIdExists(anyString());
    }

    @Test
    @DisplayName("로그인 성공")
    void login_Success() throws Exception {
        // Given
        LoginResponse loginResponse = new LoginResponse("jwt.token.here", "refresh-token", 900L);
        given(authenticationService.authenticateAndGenerateToken(anyString(), anyString()))
                .willReturn(loginResponse);

        // When & Then
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.access_token").value("jwt.token.here"));

        verify(authenticationService).authenticateAndGenerateToken("test@example.com", "password123");
    }

    @Test
    @DisplayName("로그인 실패 - 유효하지 않은 요청")
    void login_InvalidRequest() throws Exception {
        // Given - 빈 패스워드로 유효하지 않은 요청 생성
        LoginRequest invalidRequest = new LoginRequest("test@example.com", "");

        // When & Then
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidRequest)))
                .andExpect(status().isBadRequest());

        verify(authenticationService, never()).authenticateAndGenerateToken(anyString(), anyString());
    }

    @Test
    @DisplayName("로그아웃 성공 - JWT 토큰 포함, 204 본문 없음")
    void logout_WithJwtToken_Success() throws Exception {
        // Given
        String token = "jwt.token.here";
        given(jwtTokenProvider.validateToken(token)).willReturn(true);
        doNothing().when(authenticationService).logoutUser(anyString());

        // When & Then
        mockMvc.perform(post("/auth/logout")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        verify(jwtTokenProvider).validateToken(token);
        verify(authenticationService).logoutUser(token);
    }

    @Test
    @DisplayName("로그아웃 실패 - JWT 토큰 없음")
    void logout_WithoutJwtToken_Failure() throws Exception {
        // When & Then
        mockMvc.perform(post("/auth/logout"))
                .andExpect(status().is4xxClientError());

        verify(authenticationService, never()).logoutUser(anyString());
    }

    @Test
    @DisplayName("로그아웃 실패 - 유효하지 않은 토큰이면 401 INVALID_TOKEN, 서비스는 부르지 않는다")
    void logout_InvalidToken() throws Exception {
        given(jwtTokenProvider.validateToken("bad.token")).willReturn(false);

        mockMvc.perform(post("/auth/logout").header("Authorization", "Bearer bad.token"))
                .andExpect(status().isUnauthorized());

        verify(authenticationService, never()).logoutUser(anyString());
    }

    @Test
    @DisplayName("네이티브 갱신 - 본문 토큰을 그대로 쓰고 본문에 새 refresh token, Set-Cookie 없음")
    void refresh_Native_BodyToken() throws Exception {
        given(authenticationService.refreshAccessToken("old-refresh"))
                .willReturn(new TokenRefreshResponse("new-access", "new-refresh", 1800L));

        mockMvc.perform(post("/auth/refresh")
                        .header("X-Client", "hamalog-app/1.0 (iOS)")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"old-refresh\"}"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andExpect(jsonPath("$.refresh_token").value("new-refresh"));
    }

    @Test
    @DisplayName("네이티브 갱신 - 본문 토큰이 없으면 예전처럼 400 INVALID_INPUT + violations.refreshToken (본문이 아예 없어도)")
    void refresh_Native_MissingToken() throws Exception {
        mockMvc.perform(post("/auth/refresh").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.violations.refreshToken").value("Refresh token is required."));
        mockMvc.perform(post("/auth/refresh"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations.refreshToken").exists());

        verify(authenticationService, never()).refreshAccessToken(anyString());
    }

    @Test
    @DisplayName("웹 갱신 - 쿠키·본문 모두 없으면 401 REFRESH_TOKEN_MISSING (첫 방문·로그아웃 뒤)")
    void refresh_Web_NoCookie() throws Exception {
        mockMvc.perform(post("/auth/refresh").header("X-Client", "hamalog-app/1.0 (Web)"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_MISSING"));

        verify(authenticationService, never()).refreshAccessToken(anyString());
    }

    @Test
    @DisplayName("웹 로그인 - refresh token 은 HttpOnly 쿠키로, 본문 refresh_token 은 null (키는 남김)")
    void login_Web_SetsCookie() throws Exception {
        given(authenticationService.authenticateAndGenerateToken(anyString(), anyString()))
                .willReturn(new LoginResponse("access", "refresh-value", 1800L, 7L));

        mockMvc.perform(post("/auth/login")
                        .header("X-Client", "hamalog-app/1.0 (Web)")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest)))
                .andExpect(status().isOk())
                .andExpect(cookie().value("hamalog_refresh", "refresh-value"))
                .andExpect(cookie().httpOnly("hamalog_refresh", true))
                .andExpect(cookie().secure("hamalog_refresh", true))
                .andExpect(cookie().sameSite("hamalog_refresh", "Strict"))
                .andExpect(cookie().path("hamalog_refresh", "/auth"))
                .andExpect(cookie().maxAge("hamalog_refresh", 604_800))
                .andExpect(jsonPath("$.access_token").value("access"))
                .andExpect(jsonPath("$", org.hamcrest.Matchers.hasKey("refresh_token")))
                .andExpect(jsonPath("$.refresh_token").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    @DisplayName("웹 refresh token 로그아웃 - 쿠키가 없어도 204 + 쿠키 지움 (이미 로그아웃), 네이티브는 본문 없으면 400")
    void logoutByRefreshToken_Web_NoCookie() throws Exception {
        mockMvc.perform(post("/auth/logout/refresh-token").header("X-Client", "hamalog-app/1.0 (Web)"))
                .andExpect(status().isNoContent())
                .andExpect(cookie().maxAge("hamalog_refresh", 0))
                .andExpect(cookie().path("hamalog_refresh", "/auth"));
        mockMvc.perform(post("/auth/logout/refresh-token").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations.refreshToken").exists());

        verify(authenticationService, never()).logoutByRefreshToken(anyString());
    }

    @Test
    @DisplayName("웹 세션 종료 - 이 기기를 끝낼 때만 쿠키를 지운다 (다른 기기·다른 기기 모두는 그대로)")
    void terminateSessions_Web_ClearsCookieOnlyForCurrentSession() throws Exception {
        TestPrincipals.signIn(7L);

        mockMvc.perform(delete("/auth/sessions/{id}", "sid-other").header("X-Client", "hamalog-app/1.0 (Web)"))
                .andExpect(status().isNoContent())
                .andExpect(header().doesNotExist("Set-Cookie"));
        mockMvc.perform(delete("/auth/sessions").param("exceptCurrent", "true").header("X-Client", "hamalog-app/1.0 (Web)"))
                .andExpect(status().isNoContent())
                .andExpect(header().doesNotExist("Set-Cookie"));
        mockMvc.perform(delete("/auth/sessions/{id}", "sid-7").header("X-Client", "hamalog-app/1.0 (Web)"))
                .andExpect(status().isNoContent())
                .andExpect(cookie().maxAge("hamalog_refresh", 0));
        mockMvc.perform(delete("/auth/sessions").header("X-Client", "hamalog-app/1.0 (Web)"))
                .andExpect(status().isNoContent())
                .andExpect(cookie().maxAge("hamalog_refresh", 0));
        // 네이티브는 그대로 (Set-Cookie 없음)
        mockMvc.perform(delete("/auth/sessions"))
                .andExpect(status().isNoContent())
                .andExpect(header().doesNotExist("Set-Cookie"));
    }

    @Test
    @DisplayName("세션 종료 - 하나·다른 기기 모두·전부 모두 204 본문 없음")
    void terminateSessions_NoContent() throws Exception {
        TestPrincipals.signIn(7L);

        mockMvc.perform(delete("/auth/sessions/{id}", "sid-other"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        mockMvc.perform(delete("/auth/sessions").param("exceptCurrent", "true"))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/auth/sessions"))
                .andExpect(status().isNoContent());

        verify(loginSessionService).endSession(7L, "sid-other");
        verify(loginSessionService).endOtherSessions(7L, "sid-7");
        verify(loginSessionService).endAllSessions(7L);
    }

    @Test
    @DisplayName("회원탈퇴 성공 - 인증 주체의 회원 ID 와 Bearer 토큰으로 예약")
    void deleteAccount_Success() throws Exception {
        // Given
        TestPrincipals.signIn(7L);

        // When & Then
        mockMvc.perform(delete("/auth/account")
                        .header("Authorization", "Bearer jwt.token.here"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        verify(memberDeletionService).deleteMember(7L, "jwt.token.here");
    }

    @Test
    @DisplayName("회원탈퇴 실패 - 인증되지 않은 사용자는 401")
    void deleteAccount_Unauthenticated() throws Exception {
        // When & Then
        mockMvc.perform(delete("/auth/account"))
                .andExpect(status().isUnauthorized());

        verify(memberDeletionService, never()).deleteMember(any(), any());
    }

    @Test
    @DisplayName("회원탈퇴 실패 - 익명 사용자는 401")
    void deleteAccount_AnonymousUser() throws Exception {
        // Given
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));

        // When & Then
        mockMvc.perform(delete("/auth/account"))
                .andExpect(status().isUnauthorized());

        verify(memberDeletionService, never()).deleteMember(any(), any());
    }
}
