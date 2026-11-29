package com.Hamalog.service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.Hamalog.config.KakaoLoginProperties;
import com.Hamalog.domain.member.AccountType;
import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.service.oauth2.KakaoApiClient;
import com.Hamalog.service.oauth2.KakaoMemberService;
import com.Hamalog.service.oauth2.KakaoTokenInfo;
import com.Hamalog.service.oauth2.KakaoUserInfo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("카카오 앱 로그인 서비스 테스트")
class KakaoOAuth2AuthServiceTest {

    private static final long APP_ID = 1234567L;
    private static final long KAKAO_ID = 987654321L;
    private static final String TOKEN = "kakao-sdk-token";

    @Mock
    private KakaoApiClient kakaoApiClient;

    @Mock
    private KakaoMemberService kakaoMemberService;

    @Mock
    private AuthenticationService authenticationService;

    private KakaoLoginProperties properties;
    private KakaoOAuth2AuthService service;

    @BeforeEach
    void setUp() {
        properties = new KakaoLoginProperties();
        properties.setAppId(APP_ID);
        service = new KakaoOAuth2AuthService(kakaoApiClient, kakaoMemberService, authenticationService, properties);
    }

    @Test
    @DisplayName("성공: 우리 앱 토큰이면 회원을 찾거나 만들고 로그인 토큰을 발급한다")
    void success() {
        // given
        Member member = Member.builder().memberId(10L).loginId(KakaoMemberService.toLoginId(KAKAO_ID))
                .accountType(AccountType.KAKAO).nickName("하마").build();
        LoginResponse expected = new LoginResponse("access", "refresh", 1800L, 10L);
        given(kakaoApiClient.fetchTokenInfo(TOKEN)).willReturn(new KakaoTokenInfo(KAKAO_ID, APP_ID, 3600));
        given(kakaoApiClient.fetchUserInfo(TOKEN)).willReturn(new KakaoUserInfo(KAKAO_ID, "하마"));
        given(kakaoMemberService.findOrCreate(KAKAO_ID, "하마")).willReturn(member);
        given(authenticationService.issueLoginTokens(member)).willReturn(expected);

        // when
        LoginResponse response = service.loginWithKakaoAccessToken(TOKEN);

        // then
        assertThat(response).isEqualTo(expected);
    }

    @Test
    @DisplayName("실패: 다른 카카오 앱에서 발급된 토큰은 401 KAKAO_TOKEN_INVALID, 회원을 만들지 않는다")
    void otherAppToken_rejected() {
        given(kakaoApiClient.fetchTokenInfo(TOKEN)).willReturn(new KakaoTokenInfo(KAKAO_ID, 999L, 3600));

        assertThatThrownBy(() -> service.loginWithKakaoAccessToken(TOKEN))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.KAKAO_TOKEN_INVALID);

        verify(kakaoApiClient, never()).fetchUserInfo(anyString());
        verifyNoInteractions(kakaoMemberService, authenticationService);
    }

    @Test
    @DisplayName("실패: 토큰 정보와 사용자 정보의 회원번호가 다르면 거부")
    void idMismatch_rejected() {
        given(kakaoApiClient.fetchTokenInfo(TOKEN)).willReturn(new KakaoTokenInfo(KAKAO_ID, APP_ID, 3600));
        given(kakaoApiClient.fetchUserInfo(TOKEN)).willReturn(new KakaoUserInfo(KAKAO_ID + 1, "하마"));

        assertThatThrownBy(() -> service.loginWithKakaoAccessToken(TOKEN))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.KAKAO_TOKEN_INVALID);

        verify(kakaoMemberService, never()).findOrCreate(anyLong(), any());
    }

    @Test
    @DisplayName("실패: 서버에 카카오 앱 ID 가 없으면 카카오를 호출하지 않고 503 KAKAO_LOGIN_NOT_CONFIGURED")
    void appIdMissing_failClosed() {
        properties.setAppId(null);

        assertThatThrownBy(() -> service.loginWithKakaoAccessToken(TOKEN))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.KAKAO_LOGIN_NOT_CONFIGURED);

        verifyNoInteractions(kakaoApiClient, kakaoMemberService, authenticationService);
    }

    @Test
    @DisplayName("실패: 카카오 클라이언트 예외는 그대로 전달")
    void clientError_propagates() {
        given(kakaoApiClient.fetchTokenInfo(TOKEN)).willThrow(new CustomException(ErrorCode.KAKAO_API_ERROR));

        assertThatThrownBy(() -> service.loginWithKakaoAccessToken(TOKEN))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.KAKAO_API_ERROR);
    }
}
