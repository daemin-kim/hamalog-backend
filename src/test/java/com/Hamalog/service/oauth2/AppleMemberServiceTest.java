package com.Hamalog.service.oauth2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.Hamalog.domain.member.AccountType;
import com.Hamalog.domain.member.Member;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.repository.member.MemberRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;

@ExtendWith(MockitoExtension.class)
@DisplayName("Apple 회원 조회·생성 서비스 테스트")
class AppleMemberServiceTest {

    private static final String SUB = "001234.abcdef0123456789.0123";
    private static final String LOGIN_ID = "apple_" + SUB + "@oauth2.internal";
    /** 가입 시각은 주입받은 Clock 으로 찍는다 */
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);
    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private PlatformTransactionManager transactionManager;

    private AppleMemberService appleMemberService;

    @BeforeEach
    void setUp() {
        appleMemberService = new AppleMemberService(
                memberRepository, new SocialMemberResolver(memberRepository, transactionManager),
                Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE));
    }

    @Test
    @DisplayName("처음이면 APPLE 계정으로 만들고, 첫 인증의 이름·이메일을 저장한다 (휴대폰·생년월일 없음)")
    void createsWithFirstAuthProfile() {
        given(memberRepository.existsByLoginId(LOGIN_ID)).willReturn(false);
        ArgumentCaptor<Member> captor = ArgumentCaptor.forClass(Member.class);
        given(memberRepository.saveAndFlush(captor.capture())).willAnswer(inv -> inv.getArgument(0));
        given(memberRepository.findByLoginId(LOGIN_ID)).willAnswer(inv -> Optional.of(captor.getValue()));

        appleMemberService.findOrCreate(new AppleIdentity(SUB, "x@privaterelay.appleid.com", true), "  김하마 ");

        Member saved = captor.getValue();
        assertThat(saved.getLoginId()).isEqualTo(LOGIN_ID);
        assertThat(saved.getAccountType()).isEqualTo(AccountType.APPLE);
        assertThat(saved.getNickName()).isEqualTo(AppleMemberService.DEFAULT_NICKNAME);
        assertThat(saved.getName()).isEqualTo("김하마");
        assertThat(saved.getEmail()).isEqualTo("x@privaterelay.appleid.com");
        assertThat(saved.getPhoneNumber()).isNull();
        assertThat(saved.getBirth()).isNull();
        assertThat(saved.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("이후 로그인의 이름·이메일로는 덮어쓰지 않는다 (G-A3), 비어 있던 값만 채운다")
    void doesNotOverwriteLater() {
        Member existing = Member.builder().memberId(1L).loginId(LOGIN_ID).accountType(AccountType.APPLE)
                .password("{oauth2}").nickName("하마").name("김하마").createdAt(LocalDateTime.now()).build();
        given(memberRepository.existsByLoginId(LOGIN_ID)).willReturn(true);
        given(memberRepository.findByLoginId(LOGIN_ID)).willReturn(Optional.of(existing));

        Member result = appleMemberService.findOrCreate(new AppleIdentity(SUB, "late@example.com", false), "다른 이름");

        assertThat(result.getName()).isEqualTo("김하마");
        assertThat(result.getEmail()).isEqualTo("late@example.com"); // 비어 있었으므로 채움
        verify(memberRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("같은 loginId 의 이메일 가입 계정은 이어받지 않고 409 SOCIAL_ACCOUNT_CONFLICT (프로필도 채우지 않음)")
    void emailAccountIsNotAdopted() {
        Member squatter = Member.builder().memberId(1L).loginId(LOGIN_ID).accountType(AccountType.EMAIL)
                .password("$2a$10$attackerHash").nickName("공격자").createdAt(LocalDateTime.now()).build();
        given(memberRepository.existsByLoginId(LOGIN_ID)).willReturn(true);
        given(memberRepository.findByLoginId(LOGIN_ID)).willReturn(Optional.of(squatter));

        assertThatThrownBy(() -> appleMemberService.findOrCreate(new AppleIdentity(SUB, "v@example.com", false), "피해자"))
                .isInstanceOf(CustomException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SOCIAL_ACCOUNT_CONFLICT);
        assertThat(squatter.getEmail()).isNull();
        assertThat(squatter.getName()).isNull();
    }

    @Test
    @DisplayName("이름은 15자로 자르고, 공백만 있으면 저장하지 않는다")
    void normalizeName() {
        assertThat(AppleMemberService.normalizeName("John   Appleseed")).isEqualTo("John Appleseed");
        assertThat(AppleMemberService.normalizeName("Bartholomew Appleseed")).hasSize(15);
        assertThat(AppleMemberService.normalizeName("   ")).isNull();
        // 이모지는 보이는 글자 단위로 자른다 (반으로 잘린 서로게이트가 남지 않음)
        String emojiName = AppleMemberService.normalizeName("🦛".repeat(20));
        assertThat(emojiName).isEqualTo("🦛".repeat(15));
        assertThat(com.Hamalog.validation.TextLength.graphemes(emojiName)).isEqualTo(15);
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
