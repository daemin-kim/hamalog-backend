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

import com.Hamalog.domain.member.AccountType;
import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.auth.request.AppleTokenLoginRequest;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.service.oauth2.AppleAuthClient;
import com.Hamalog.service.oauth2.AppleIdentity;
import com.Hamalog.service.oauth2.AppleMemberService;
import com.Hamalog.service.oauth2.AppleTokenVerifier;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("Apple로 로그인 서비스 테스트")
class AppleOAuth2AuthServiceTest {

    private static final String SUB = "001234.abc.0123";

    @Mock
    private AppleTokenVerifier appleTokenVerifier;

    @Mock
    private AppleMemberService appleMemberService;

    @Mock
    private AppleAuthClient appleAuthClient;

    @Mock
    private AuthenticationService authenticationService;

    @InjectMocks
    private AppleOAuth2AuthService service;

    private Member member;
    private LoginResponse loginResponse;

    @BeforeEach
    void setUp() {
        member = Member.builder().memberId(5L).loginId("apple_" + SUB + "@oauth2.internal")
                .accountType(AccountType.APPLE).nickName("애플유저").build();
        loginResponse = new LoginResponse("access", "refresh", 1800L, 5L, true);
    }

    @Test
    @DisplayName("성공: 검증한 sub 로 회원을 찾거나 만들고, 첫 인증 이름을 넘기고, 약관 플래그가 담긴 응답을 준다")
    void success() {
        AppleTokenLoginRequest request = new AppleTokenLoginRequest("id-token", null,
                new AppleTokenLoginRequest.FullName("하마", "김"), "nonce");
        given(appleTokenVerifier.verifyIdentityToken("id-token", "nonce"))
                .willReturn(new AppleIdentity(SUB, "a@privaterelay.appleid.com", true));
        given(appleMemberService.findOrCreate(any(AppleIdentity.class), any())).willReturn(member);
        given(authenticationService.issueLoginTokens(member)).willReturn(loginResponse);

        LoginResponse response = service.login(request);

        assertThat(response.termsConsentRequired()).isTrue();
        verify(appleMemberService).findOrCreate(new AppleIdentity(SUB, "a@privaterelay.appleid.com", true), "김하마");
        verifyNoInteractions(appleAuthClient); // authorizationCode 없음
    }

    @Test
    @DisplayName("authorizationCode 가 있으면 교환해 Apple refresh token 을 보관한다")
    void storesAppleRefreshToken() {
        given(appleTokenVerifier.verifyIdentityToken(anyString(), any())).willReturn(new AppleIdentity(SUB, null, false));
        given(appleMemberService.findOrCreate(any(), any())).willReturn(member);
        given(appleAuthClient.exchangeAuthorizationCode("code")).willReturn(Optional.of("apple-rt"));
        given(authenticationService.issueLoginTokens(member)).willReturn(loginResponse);

        service.login(new AppleTokenLoginRequest("id-token", "code", null, null));

        verify(appleMemberService).saveAppleRefreshToken(5L, "apple-rt");
    }

    @Test
    @DisplayName("탈퇴 유예 중이면 Apple 토큰을 교환·보관하지 않는다 (최종 삭제 때 폐기되지 않고 남지 않게)")
    void deletionScheduledMemberDoesNotStoreAppleToken() {
        member.scheduleDeletion(java.time.LocalDateTime.now(), 30);
        given(appleTokenVerifier.verifyIdentityToken(anyString(), any())).willReturn(new AppleIdentity(SUB, null, false));
        given(appleMemberService.findOrCreate(any(), any())).willReturn(member);
        given(authenticationService.issueLoginTokens(member))
                .willThrow(com.Hamalog.exception.member.AccountDeletionScheduledException.of(member.getDeletionDueAt()));

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> service.login(new AppleTokenLoginRequest("id-token", "code", null, "nonce")))
                .isInstanceOf(com.Hamalog.exception.member.AccountDeletionScheduledException.class);
        verifyNoInteractions(appleAuthClient);
        verify(appleMemberService, never()).saveAppleRefreshToken(any(), any());
    }

    @Test
    @DisplayName("교환이 실패해도 로그인은 진행한다")
    void exchangeFailureDoesNotBlockLogin() {
        given(appleTokenVerifier.verifyIdentityToken(anyString(), any())).willReturn(new AppleIdentity(SUB, null, false));
        given(appleMemberService.findOrCreate(any(), any())).willReturn(member);
        given(appleAuthClient.exchangeAuthorizationCode("code")).willThrow(new IllegalStateException("apple down"));
        given(authenticationService.issueLoginTokens(member)).willReturn(loginResponse);

        assertThat(service.login(new AppleTokenLoginRequest("id-token", "code", null, null))).isSameAs(loginResponse);
        verify(appleMemberService, never()).saveAppleRefreshToken(anyLong(), any());
    }

    @Test
    @DisplayName("검증 실패면 회원을 만들지 않는다")
    void invalidToken() {
        given(appleTokenVerifier.verifyIdentityToken(anyString(), any()))
                .willThrow(new CustomException(ErrorCode.APPLE_TOKEN_INVALID));

        assertThatThrownBy(() -> service.login(new AppleTokenLoginRequest("bad", null, null, null)))
                .extracting("errorCode").isEqualTo(ErrorCode.APPLE_TOKEN_INVALID);
        verifyNoInteractions(appleMemberService, authenticationService);
    }

    @Test
    @DisplayName("이름 표시: 한글이면 성이름, 아니면 이름 성, 하나만 있으면 그 값")
    void displayName() {
        assertThat(new AppleTokenLoginRequest.FullName("하마", "김").toDisplayName()).isEqualTo("김하마");
        assertThat(new AppleTokenLoginRequest.FullName("John", "Appleseed").toDisplayName()).isEqualTo("John Appleseed");
        assertThat(new AppleTokenLoginRequest.FullName("하마", null).toDisplayName()).isEqualTo("하마");
        assertThat(new AppleTokenLoginRequest.FullName(" ", "")).extracting(AppleTokenLoginRequest.FullName::toDisplayName)
                .isNull();
    }
}
