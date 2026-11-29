package com.Hamalog.service.auth;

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
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.service.oauth2.AppleMemberService;
import com.Hamalog.service.oauth2.AppleNotificationEvent;
import com.Hamalog.service.oauth2.AppleTokenVerifier;
import com.Hamalog.service.security.RefreshTokenService;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("Apple 서버 간 알림 처리 테스트")
class AppleNotificationServiceTest {

    private static final String SUB = "001234.abc.0123";
    private static final String LOGIN_ID = "apple_" + SUB + "@oauth2.internal";

    @Mock
    private AppleTokenVerifier appleTokenVerifier;

    @Mock
    private AppleMemberService appleMemberService;

    @Mock
    private RefreshTokenService refreshTokenService;

    @Mock
    private MemberDeletionService memberDeletionService;

    @InjectMocks
    private AppleNotificationService service;

    private Member member;

    @BeforeEach
    void setUp() {
        member = Member.builder().memberId(9L).loginId(LOGIN_ID).accountType(AccountType.APPLE).nickName("하마").build();
    }

    private void stubEvent(String type) {
        given(appleTokenVerifier.verifyNotification("payload"))
                .willReturn(new AppleNotificationEvent(type, SUB, null));
        given(appleMemberService.findBySub(SUB)).willReturn(Optional.of(member));
    }

    @Test
    @DisplayName("consent-revoked: 모든 RefreshToken 폐기, 보관한 Apple 토큰 삭제, 탈퇴는 하지 않음")
    void consentRevoked() {
        stubEvent(AppleNotificationEvent.CONSENT_REVOKED);

        service.handle("payload");

        verify(refreshTokenService).revokeAllByMemberId(9L);
        verify(appleMemberService).saveAppleRefreshToken(9L, null);
        verifyNoInteractions(memberDeletionService);
    }

    @Test
    @DisplayName("account-delete: RefreshToken 폐기 + 탈퇴 예약")
    void accountDelete() {
        stubEvent(AppleNotificationEvent.ACCOUNT_DELETE);

        service.handle("payload");

        verify(refreshTokenService).revokeAllByMemberId(9L);
        verify(memberDeletionService).deleteMember(LOGIN_ID, null);
    }

    @Test
    @DisplayName("email-disabled / email-enabled: 이메일 전달 상태만 기록")
    void emailEvents() {
        stubEvent(AppleNotificationEvent.EMAIL_DISABLED);
        service.handle("payload");
        verify(appleMemberService).updateEmailDelivery(9L, false);

        stubEvent(AppleNotificationEvent.EMAIL_ENABLED);
        service.handle("payload");
        verify(appleMemberService).updateEmailDelivery(9L, true);

        verifyNoInteractions(refreshTokenService, memberDeletionService);
    }

    @Test
    @DisplayName("모르는 sub 는 아무것도 하지 않는다 (200 으로 무시)")
    void unknownSub() {
        given(appleTokenVerifier.verifyNotification("payload"))
                .willReturn(new AppleNotificationEvent(AppleNotificationEvent.ACCOUNT_DELETE, SUB, null));
        given(appleMemberService.findBySub(SUB)).willReturn(Optional.empty());

        service.handle("payload");

        verifyNoInteractions(refreshTokenService, memberDeletionService);
        verify(appleMemberService, never()).saveAppleRefreshToken(anyLong(), any());
    }

    @Test
    @DisplayName("검증 실패는 그대로 전달 (컨트롤러가 400)")
    void invalid() {
        given(appleTokenVerifier.verifyNotification(anyString()))
                .willThrow(new CustomException(ErrorCode.APPLE_NOTIFICATION_INVALID));

        assertThatThrownBy(() -> service.handle("forged"))
                .extracting("errorCode").isEqualTo(ErrorCode.APPLE_NOTIFICATION_INVALID);
        verifyNoInteractions(appleMemberService, refreshTokenService, memberDeletionService);
    }
}
