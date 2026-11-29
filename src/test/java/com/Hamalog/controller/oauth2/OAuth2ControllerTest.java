package com.Hamalog.controller.oauth2;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.handler.ExceptionHandlerUtils;
import com.Hamalog.handler.GlobalExceptionHandler;
import com.Hamalog.logging.StructuredLogger;
import com.Hamalog.security.filter.TrustedProxyService;
import com.Hamalog.security.validation.InputValidationUtil;
import com.Hamalog.service.auth.KakaoOAuth2AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@ExtendWith(MockitoExtension.class)
@DisplayName("OAuth2Controller 테스트")
class OAuth2ControllerTest {

    @Mock
    private KakaoOAuth2AuthService kakaoOAuth2AuthService;

    @Mock
    private StructuredLogger structuredLogger;

    @Mock
    private ExceptionHandlerUtils handlerUtils;

    @Mock
    private TrustedProxyService trustedProxyService;

    @Mock
    private InputValidationUtil inputValidationUtil;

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

    @Test
    @DisplayName("예전 RN 리다이렉트 경로(GET /oauth2/auth/kakao/callback)는 더 이상 없다")
    void legacyRnRedirectRemoved() throws Exception {
        mockMvc.perform(get("/oauth2/auth/kakao/callback").param("code", "c").param("state", "s"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/oauth2/auth/kakao"))
                .andExpect(status().isNotFound());
    }
}
