package com.Hamalog.controller.oauth2;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.dto.auth.request.AppleTokenLoginRequest;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.handler.ExceptionHandlerUtils;
import com.Hamalog.handler.GlobalExceptionHandler;
import com.Hamalog.logging.StructuredLogger;
import com.Hamalog.security.RefreshTokenCookies;
import com.Hamalog.security.filter.TrustedProxyService;
import com.Hamalog.security.validation.InputValidationUtil;
import com.Hamalog.service.auth.AppleNotificationService;
import com.Hamalog.service.auth.AppleOAuth2AuthService;
import com.Hamalog.service.auth.GoogleOAuth2AuthService;
import com.Hamalog.service.auth.KakaoOAuth2AuthService;
import jakarta.validation.Validation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@ExtendWith(MockitoExtension.class)
@DisplayName("OAuth2Controller 테스트")
class OAuth2ControllerTest {

    @Mock
    private KakaoOAuth2AuthService kakaoOAuth2AuthService;

    @Mock
    private AppleOAuth2AuthService appleOAuth2AuthService;

    @Mock
    private AppleNotificationService appleNotificationService;

    @Mock
    private GoogleOAuth2AuthService googleOAuth2AuthService;

    @Mock
    private StructuredLogger structuredLogger;

    @Mock
    private ExceptionHandlerUtils handlerUtils;

    @Mock
    private TrustedProxyService trustedProxyService;

    @Mock
    private InputValidationUtil inputValidationUtil;

    /** 실제 쿠키 처리 (웹 앱이 아닌 요청은 예전과 같은 응답) */
    @Spy
    private RefreshTokenCookies refreshTokenCookies = new RefreshTokenCookies(
            "http://localhost:3000", 604_800_000L, true, new MockEnvironment(),
            Validation.buildDefaultValidatorFactory().getValidator());

    @InjectMocks
    private OAuth2Controller oAuth2Controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(oAuth2Controller)
                .setControllerAdvice(new GlobalExceptionHandler(
                        structuredLogger, handlerUtils, trustedProxyService, inputValidationUtil, null))
                .build();
    }

    @Nested
    @DisplayName("POST /oauth2/kakao/token")
    class KakaoTokenLogin {

        @Test
        @DisplayName("성공: /auth/login 과 같은 형식의 토큰 응답")
        void success() throws Exception {
            given(kakaoOAuth2AuthService.loginWithKakaoAccessToken("kakao-token"))
                    .willReturn(new LoginResponse("access", "refresh", 1800L, 7L));

            mockMvc.perform(post("/oauth2/kakao/token")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"kakaoAccessToken\":\"kakao-token\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.access_token").value("access"))
                    .andExpect(jsonPath("$.refresh_token").value("refresh"))
                    .andExpect(jsonPath("$.expires_in").value(1800))
                    .andExpect(jsonPath("$.token_type").value("Bearer"))
                    .andExpect(jsonPath("$.member_id").value(7));
        }

        @Test
        @DisplayName("웹 앱(X-Client (Web)): refresh token 은 HttpOnly 쿠키로, 본문 refresh_token 은 null")
        void webClient_setsRefreshCookie() throws Exception {
            given(kakaoOAuth2AuthService.loginWithKakaoAccessToken("kakao-token"))
                    .willReturn(new LoginResponse("access", "refresh", 1800L, 7L));

            mockMvc.perform(post("/oauth2/kakao/token")
                            .header("X-Client", "hamalog-app/1.0 (Web)")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"kakaoAccessToken\":\"kakao-token\"}"))
                    .andExpect(status().isOk())
                    .andExpect(cookie().value("hamalog_refresh", "refresh"))
                    .andExpect(cookie().httpOnly("hamalog_refresh", true))
                    .andExpect(jsonPath("$.access_token").value("access"))
                    .andExpect(jsonPath("$.refresh_token").value(org.hamcrest.Matchers.nullValue()));
        }

        @Test
        @DisplayName("실패: 토큰이 비어 있으면 400 이고 서비스는 호출하지 않는다")
        void blankToken_returns400() throws Exception {
            mockMvc.perform(post("/oauth2/kakao/token")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"kakaoAccessToken\":\" \"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.violations.kakaoAccessToken").exists());

            verify(kakaoOAuth2AuthService, never()).loginWithKakaoAccessToken(anyString());
        }

        @Test
        @DisplayName("실패: 카카오가 토큰을 거부하면 401 KAKAO_TOKEN_INVALID")
        void invalidKakaoToken_returns401() throws Exception {
            given(kakaoOAuth2AuthService.loginWithKakaoAccessToken("expired"))
                    .willThrow(new CustomException(ErrorCode.KAKAO_TOKEN_INVALID));

            mockMvc.perform(post("/oauth2/kakao/token")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"kakaoAccessToken\":\"expired\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("KAKAO_TOKEN_INVALID"));
        }

        @Test
        @DisplayName("실패: 카카오 서버 오류는 502, 앱 ID 미설정은 503")
        void upstreamAndConfigErrors() throws Exception {
            given(kakaoOAuth2AuthService.loginWithKakaoAccessToken("a"))
                    .willThrow(new CustomException(ErrorCode.KAKAO_API_ERROR));
            given(kakaoOAuth2AuthService.loginWithKakaoAccessToken("b"))
                    .willThrow(new CustomException(ErrorCode.KAKAO_LOGIN_NOT_CONFIGURED));

            mockMvc.perform(post("/oauth2/kakao/token")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"kakaoAccessToken\":\"a\"}"))
                    .andExpect(status().isBadGateway());
            mockMvc.perform(post("/oauth2/kakao/token")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"kakaoAccessToken\":\"b\"}"))
                    .andExpect(status().isServiceUnavailable());
        }
    }

    @Nested
    @DisplayName("POST /oauth2/apple/token")
    class AppleTokenLogin {

        @Test
        @DisplayName("성공: identityToken·fullName·nonce 를 받아 로그인 응답(약관 플래그 포함)을 준다")
        void success() throws Exception {
            given(appleOAuth2AuthService.login(any(AppleTokenLoginRequest.class)))
                    .willReturn(new LoginResponse("access", "refresh", 1800L, 3L, true));

            mockMvc.perform(post("/oauth2/apple/token")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"identityToken":"eyJ...","authorizationCode":"c1",
                                     "fullName":{"givenName":"하마","familyName":"김"},"nonce":"n"}
                                    """))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.access_token").value("access"))
                    .andExpect(jsonPath("$.member_id").value(3))
                    .andExpect(jsonPath("$.terms_consent_required").value(true));

            verify(appleOAuth2AuthService).login(new AppleTokenLoginRequest("eyJ...", "c1",
                    new AppleTokenLoginRequest.FullName("하마", "김"), "n"));
        }

        @Test
        @DisplayName("실패: identityToken·nonce 가 없으면 400, 검증 실패는 401")
        void errors() throws Exception {
            mockMvc.perform(post("/oauth2/apple/token").contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.violations.identityToken").exists())
                    .andExpect(jsonPath("$.violations.nonce").exists());

            given(appleOAuth2AuthService.login(any(AppleTokenLoginRequest.class)))
                    .willThrow(new CustomException(ErrorCode.APPLE_TOKEN_INVALID));
            mockMvc.perform(post("/oauth2/apple/token").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"identityToken\":\"forged\",\"nonce\":\"n\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("APPLE_TOKEN_INVALID"));
        }
    }

    @Nested
    @DisplayName("POST /oauth2/apple/notifications")
    class AppleNotifications {

        @Test
        @DisplayName("처리되면 200, 검증 실패는 400")
        void handle() throws Exception {
            mockMvc.perform(post("/oauth2/apple/notifications").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"payload\":\"signed\"}"))
                    .andExpect(status().isOk());
            verify(appleNotificationService).handle("signed");

            doThrow(new CustomException(ErrorCode.APPLE_NOTIFICATION_INVALID))
                    .when(appleNotificationService).handle("forged");
            mockMvc.perform(post("/oauth2/apple/notifications").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"payload\":\"forged\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("APPLE_NOTIFICATION_INVALID"));
        }
    }

    @Nested
    @DisplayName("POST /oauth2/google/token")
    class GoogleTokenLogin {

        @Test
        @DisplayName("성공: { idToken } 을 서비스에 넘기고 /auth/login 과 같은 형식의 토큰 응답")
        void success() throws Exception {
            given(googleOAuth2AuthService.login("eyJ.google.token"))
                    .willReturn(new LoginResponse("access", "refresh", 1800L, 7L, true));

            mockMvc.perform(post("/oauth2/google/token")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"idToken\":\"eyJ.google.token\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.access_token").value("access"))
                    .andExpect(jsonPath("$.refresh_token").value("refresh"))
                    .andExpect(jsonPath("$.token_type").value("Bearer"))
                    .andExpect(jsonPath("$.member_id").value(7))
                    .andExpect(jsonPath("$.terms_consent_required").value(true))
                    .andExpect(cookie().doesNotExist("hamalog_refresh"));
        }

        @Test
        @DisplayName("웹 앱(X-Client (Web)): refresh token 은 HttpOnly 쿠키로, 본문 refresh_token 은 null")
        void webClient_setsRefreshCookie() throws Exception {
            given(googleOAuth2AuthService.login("eyJ.google.token"))
                    .willReturn(new LoginResponse("access", "refresh", 1800L, 7L, true));

            mockMvc.perform(post("/oauth2/google/token")
                            .header("X-Client", "hamalog-app/1.0 (Web)")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"idToken\":\"eyJ.google.token\"}"))
                    .andExpect(status().isOk())
                    .andExpect(cookie().value("hamalog_refresh", "refresh"))
                    .andExpect(cookie().httpOnly("hamalog_refresh", true))
                    .andExpect(cookie().sameSite("hamalog_refresh", "Strict"))
                    .andExpect(jsonPath("$.refresh_token").value(org.hamcrest.Matchers.nullValue()));
        }

        @Test
        @DisplayName("실패: idToken 이 비었거나 4096자를 넘으면 400 이고 서비스는 호출하지 않는다")
        void invalidBody_returns400() throws Exception {
            mockMvc.perform(post("/oauth2/google/token").contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.violations.idToken").exists());
            mockMvc.perform(post("/oauth2/google/token").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"idToken\":\"" + "a".repeat(4097) + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.violations.idToken").exists());

            verify(googleOAuth2AuthService, never()).login(anyString());
        }

        @Test
        @DisplayName("실패: 서비스 오류 코드를 그대로 (401 GOOGLE_TOKEN_INVALID · 502 GOOGLE_API_ERROR · 503 GOOGLE_LOGIN_NOT_CONFIGURED)")
        void serviceErrors() throws Exception {
            given(googleOAuth2AuthService.login("a")).willThrow(new CustomException(ErrorCode.GOOGLE_TOKEN_INVALID));
            given(googleOAuth2AuthService.login("b")).willThrow(new CustomException(ErrorCode.GOOGLE_API_ERROR));
            given(googleOAuth2AuthService.login("c")).willThrow(new CustomException(ErrorCode.GOOGLE_LOGIN_NOT_CONFIGURED));

            mockMvc.perform(post("/oauth2/google/token").contentType(MediaType.APPLICATION_JSON).content("{\"idToken\":\"a\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("GOOGLE_TOKEN_INVALID"));
            mockMvc.perform(post("/oauth2/google/token").contentType(MediaType.APPLICATION_JSON).content("{\"idToken\":\"b\"}"))
                    .andExpect(status().isBadGateway())
                    .andExpect(jsonPath("$.code").value("GOOGLE_API_ERROR"));
            mockMvc.perform(post("/oauth2/google/token").contentType(MediaType.APPLICATION_JSON).content("{\"idToken\":\"c\"}"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("GOOGLE_LOGIN_NOT_CONFIGURED"));
        }
    }

    @Test
    @DisplayName("예전 RN 리다이렉트 경로(GET /oauth2/auth/kakao/callback)는 더 이상 없다")
    void legacyRnRedirectRemoved() throws Exception {
        mockMvc.perform(get("/oauth2/auth/kakao/callback").param("code", "c").param("state", "s"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/oauth2/auth/kakao"))
                .andExpect(status().isNotFound());
    }
}
