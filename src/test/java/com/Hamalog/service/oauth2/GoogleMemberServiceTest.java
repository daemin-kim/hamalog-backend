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
import com.Hamalog.validation.TextLength;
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
@DisplayName("Google 회원 조회·생성 서비스 테스트")
class GoogleMemberServiceTest {

    private static final String SUB = "109876543210987654321";
    private static final String LOGIN_ID = "google_" + SUB + "@oauth2.internal";
    /** 가입 시각은 주입받은 Clock 으로 찍는다 */
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 5, 12, 0);
    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private PlatformTransactionManager transactionManager;

    private GoogleMemberService googleMemberService;

    @BeforeEach
    void setUp() {
        googleMemberService = new GoogleMemberService(
                new SocialMemberResolver(memberRepository, transactionManager),
                Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE));
    }

    @Test
    @DisplayName("처음이면 GOOGLE 계정으로 만들고 이름·이메일을 저장한다 (닉네임 '구글유저', 휴대폰·생년월일 없음, 비밀번호 로그인 불가 표식)")
    void createsGoogleMember() {
        given(memberRepository.existsByLoginId(LOGIN_ID)).willReturn(false);
        ArgumentCaptor<Member> captor = ArgumentCaptor.forClass(Member.class);
        given(memberRepository.saveAndFlush(captor.capture())).willAnswer(inv -> inv.getArgument(0));
        given(memberRepository.findByLoginId(LOGIN_ID)).willAnswer(inv -> Optional.of(captor.getValue()));

        googleMemberService.findOrCreate(new GoogleIdentity(SUB, "hama@gmail.com", "  김하마 "));

        Member saved = captor.getValue();
        assertThat(saved.getLoginId()).isEqualTo(LOGIN_ID);
        assertThat(saved.getAccountType()).isEqualTo(AccountType.GOOGLE);
        assertThat(saved.getPassword()).isEqualTo(SocialMemberResolver.OAUTH2_PASSWORD_MARKER);
        assertThat(saved.getNickName()).isEqualTo(GoogleMemberService.DEFAULT_NICKNAME);
        assertThat(saved.getName()).isEqualTo("김하마");
        assertThat(saved.getEmail()).isEqualTo("hama@gmail.com");
        assertThat(saved.getPhoneNumber()).isNull();
        assertThat(saved.getBirth()).isNull();
        assertThat(saved.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("이후 로그인의 이름·이메일로는 덮어쓰지 않고, 비어 있던 값만 채운다")
    void doesNotOverwriteLater() {
        Member existing = Member.builder().memberId(1L).loginId(LOGIN_ID).accountType(AccountType.GOOGLE)
                .password("{oauth2}").nickName("하마").name("김하마").createdAt(NOW).build();
        given(memberRepository.existsByLoginId(LOGIN_ID)).willReturn(true);
        given(memberRepository.findByLoginId(LOGIN_ID)).willReturn(Optional.of(existing));

        Member result = googleMemberService.findOrCreate(new GoogleIdentity(SUB, "late@gmail.com", "다른 이름"));

        assertThat(result.getName()).isEqualTo("김하마");
        assertThat(result.getEmail()).isEqualTo("late@gmail.com");
        verify(memberRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("같은 loginId 의 다른 종류 계정(KAKAO 등)·비밀번호 계정은 이어받지 않고 409 SOCIAL_ACCOUNT_CONFLICT")
    void otherAccountIsNotAdopted() {
        Member other = Member.builder().memberId(1L).loginId(LOGIN_ID).accountType(AccountType.KAKAO)
                .password("{oauth2}").nickName("하마").createdAt(NOW).build();
        given(memberRepository.existsByLoginId(LOGIN_ID)).willReturn(true);
        given(memberRepository.findByLoginId(LOGIN_ID)).willReturn(Optional.of(other));

        assertThatThrownBy(() -> googleMemberService.findOrCreate(new GoogleIdentity(SUB, "v@gmail.com", "피해자")))
                .isInstanceOf(CustomException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SOCIAL_ACCOUNT_CONFLICT);
        assertThat(other.getEmail()).isNull();
    }

    @Test
    @DisplayName("이름은 공백을 정리하고 보이는 글자 15자로 자르며, 비면 저장하지 않는다. 255자 넘는 이메일은 저장하지 않는다")
    void normalizesProfile() {
        assertThat(GoogleMemberService.normalizeName("Hama   Kim")).isEqualTo("Hama Kim");
        assertThat(GoogleMemberService.normalizeName("Bartholomew Appleseed")).hasSize(15);
        assertThat(GoogleMemberService.normalizeName("   ")).isNull();
        assertThat(GoogleMemberService.normalizeName(null)).isNull();
        String emojiName = GoogleMemberService.normalizeName("🦛".repeat(20));
        assertThat(emojiName).isEqualTo("🦛".repeat(15));
        assertThat(TextLength.graphemes(emojiName)).isEqualTo(15);

        given(memberRepository.existsByLoginId(LOGIN_ID)).willReturn(false);
        ArgumentCaptor<Member> captor = ArgumentCaptor.forClass(Member.class);
        given(memberRepository.saveAndFlush(captor.capture())).willAnswer(inv -> inv.getArgument(0));
        given(memberRepository.findByLoginId(LOGIN_ID)).willAnswer(inv -> Optional.of(captor.getValue()));
        googleMemberService.findOrCreate(new GoogleIdentity(SUB, "a".repeat(250) + "@g.com", null));
        assertThat(captor.getValue().getEmail()).isNull();
        assertThat(captor.getValue().getName()).isNull();
    }

    @Test
    @DisplayName("예상하지 못한 sub 형식(공백·너무 김·없음)은 GOOGLE_TOKEN_INVALID")
    void unexpectedSub() {
        assertThat(GoogleMemberService.toLoginId(SUB)).isEqualTo(LOGIN_ID);
        for (String sub : new String[] {"has space", "x".repeat(58), "", null, "a@b"}) {
            assertThatThrownBy(() -> GoogleMemberService.toLoginId(sub))
                    .extracting("errorCode").isEqualTo(ErrorCode.GOOGLE_TOKEN_INVALID);
        }
    }
}
