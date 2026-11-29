package com.Hamalog.service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.Hamalog.domain.events.member.MemberDeletedEvent;
import com.Hamalog.domain.member.AccountType;
import com.Hamalog.domain.member.Member;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.service.oauth2.AppleAuthClient;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("탈퇴 접수 시 Apple 토큰 폐기 테스트")
class AppleTokenRevocationHandlerTest {

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private AppleAuthClient appleAuthClient;

    @InjectMocks
    private AppleTokenRevocationHandler handler;

    private static Member appleMember(String appleRefreshToken) {
        return Member.builder().memberId(3L).loginId("apple_x@oauth2.internal").accountType(AccountType.APPLE)
                .nickName("하마").appleRefreshToken(appleRefreshToken).build();
    }

    @Test
    @DisplayName("Apple 회원이고 보관한 토큰이 있으면 폐기하고 지운다")
    void revokes() {
        Member member = appleMember("apple-rt");
        given(memberRepository.findById(3L)).willReturn(Optional.of(member));
        given(appleAuthClient.revokeRefreshToken("apple-rt")).willReturn(true);

        handler.revokeOnDeletionRequest(new MemberDeletedEvent(member.getLoginId(), null, 3L));

        assertThat(member.getAppleRefreshToken()).isNull();
    }

    @Test
    @DisplayName("폐기에 실패하거나 예외가 나도 탈퇴 흐름에 예외를 던지지 않는다")
    void failureIsSwallowed() {
        Member member = appleMember("apple-rt");
        given(memberRepository.findById(3L)).willReturn(Optional.of(member));
        given(appleAuthClient.revokeRefreshToken(anyString())).willThrow(new IllegalStateException("apple down"));

        assertThatCode(() -> handler.revokeOnDeletionRequest(new MemberDeletedEvent(member.getLoginId(), null, 3L)))
                .doesNotThrowAnyException();
        assertThat(member.getAppleRefreshToken()).isEqualTo("apple-rt");
    }

    @Test
    @DisplayName("보관한 토큰이 없거나(팀 키 미설정) Apple 회원이 아니면 호출하지 않는다")
    void skips() {
        given(memberRepository.findById(3L)).willReturn(Optional.of(appleMember(null)));
        handler.revokeOnDeletionRequest(new MemberDeletedEvent("apple_x@oauth2.internal", null, 3L));

        Member emailMember = Member.builder().memberId(4L).loginId("a@b.com").nickName("하마").build();
        given(memberRepository.findById(4L)).willReturn(Optional.of(emailMember));
        handler.revokeOnDeletionRequest(new MemberDeletedEvent("a@b.com", null, 4L));

        verifyNoInteractions(appleAuthClient);
        verify(memberRepository).findById(4L);
    }
}
