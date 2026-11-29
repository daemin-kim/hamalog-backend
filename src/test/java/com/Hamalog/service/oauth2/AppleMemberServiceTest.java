package com.Hamalog.service.oauth2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.Hamalog.domain.member.AccountType;
import com.Hamalog.domain.member.Member;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.repository.member.MemberRepository;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("Apple 회원 조회·생성 서비스 테스트")
class AppleMemberServiceTest {

    private static final String SUB = "001234.abcdef0123456789.0123";
    private static final String LOGIN_ID = "apple_" + SUB + "@oauth2.internal";

    @Mock
    private MemberRepository memberRepository;

    @InjectMocks
    private AppleMemberService appleMemberService;

    @Test
    @DisplayName("처음이면 APPLE 계정으로 만들고, 첫 인증의 이름·이메일을 저장한다 (휴대폰·생년월일 없음)")
    void createsWithFirstAuthProfile() {
        given(memberRepository.findByLoginId(LOGIN_ID)).willReturn(Optional.empty());
        given(memberRepository.save(any(Member.class))).willAnswer(inv -> inv.getArgument(0));

        appleMemberService.findOrCreate(new AppleIdentity(SUB, "x@privaterelay.appleid.com", true), "  김하마 ");

        ArgumentCaptor<Member> captor = ArgumentCaptor.forClass(Member.class);
        verify(memberRepository).save(captor.capture());
        Member saved = captor.getValue();
        assertThat(saved.getLoginId()).isEqualTo(LOGIN_ID);
        assertThat(saved.getAccountType()).isEqualTo(AccountType.APPLE);
        assertThat(saved.getNickName()).isEqualTo(AppleMemberService.DEFAULT_NICKNAME);
        assertThat(saved.getName()).isEqualTo("김하마");
        assertThat(saved.getEmail()).isEqualTo("x@privaterelay.appleid.com");
        assertThat(saved.getPhoneNumber()).isNull();
        assertThat(saved.getBirth()).isNull();
    }

    @Test
    @DisplayName("이후 로그인의 이름·이메일로는 덮어쓰지 않는다 (G-A3), 비어 있던 값만 채운다")
    void doesNotOverwriteLater() {
        Member existing = Member.builder().memberId(1L).loginId(LOGIN_ID).accountType(AccountType.APPLE)
                .nickName("하마").name("김하마").createdAt(LocalDateTime.now()).build();
        given(memberRepository.findByLoginId(LOGIN_ID)).willReturn(Optional.of(existing));

        Member result = appleMemberService.findOrCreate(new AppleIdentity(SUB, "late@example.com", false), "다른 이름");

        assertThat(result.getName()).isEqualTo("김하마");
        assertThat(result.getEmail()).isEqualTo("late@example.com"); // 비어 있었으므로 채움
        verify(memberRepository, never()).save(any());
    }

    @Test
    @DisplayName("이름은 15자로 자르고, 공백만 있으면 저장하지 않는다")
    void normalizeName() {
        assertThat(AppleMemberService.normalizeName("John   Appleseed")).isEqualTo("John Appleseed");
        assertThat(AppleMemberService.normalizeName("Bartholomew Appleseed")).hasSize(15);
        assertThat(AppleMemberService.normalizeName("   ")).isNull();
        assertThat(AppleMemberService.normalizeName(null)).isNull();
    }

    @Test
    @DisplayName("예상하지 못한 sub 형식은 APPLE_TOKEN_INVALID, 알림 조회에선 empty")
    void unexpectedSub() {
        assertThatThrownBy(() -> AppleMemberService.toLoginId("has space"))
                .extracting("errorCode").isEqualTo(ErrorCode.APPLE_TOKEN_INVALID);
        assertThat(appleMemberService.findBySub("x".repeat(80))).isEmpty();
    }
}
