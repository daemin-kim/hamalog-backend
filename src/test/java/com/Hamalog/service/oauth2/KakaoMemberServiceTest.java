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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;

@ExtendWith(MockitoExtension.class)
@DisplayName("카카오 회원 조회·생성 서비스 테스트")
class KakaoMemberServiceTest {

    private static final long KAKAO_ID = 12345L;
    private static final String LOGIN_ID = "kakao_12345@oauth2.internal";
    /** 가입 시각은 주입받은 Clock 으로 찍는다 */
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);
    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private PlatformTransactionManager transactionManager;

    private KakaoMemberService kakaoMemberService;

    @BeforeEach
    void setUp() {
        kakaoMemberService = new KakaoMemberService(new SocialMemberResolver(memberRepository, transactionManager),
                Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE));
    }

    private static Member.MemberBuilder kakaoMember() {
        return Member.builder().memberId(1L).loginId(LOGIN_ID).nickName("하마").password("{oauth2}")
                .accountType(AccountType.KAKAO).createdAt(LocalDateTime.now());
    }

    @Nested
    @DisplayName("신규 카카오 회원")
    class NewMember {

        @Test
        @DisplayName("이름·휴대폰·생년월일 없이 KAKAO 계정으로 만든다 (가짜 값 없음)")
        void createsWithoutPlaceholderProfile() {
            // given
            given(memberRepository.existsByLoginId(LOGIN_ID)).willReturn(false);
            ArgumentCaptor<Member> captor = ArgumentCaptor.forClass(Member.class);
            given(memberRepository.saveAndFlush(captor.capture())).willAnswer(inv -> inv.getArgument(0));
            given(memberRepository.findByLoginId(LOGIN_ID)).willAnswer(inv -> Optional.of(captor.getValue()));

            // when
            kakaoMemberService.findOrCreate(KAKAO_ID, "하마");

            // then
            Member saved = captor.getValue();
            assertThat(saved.getLoginId()).isEqualTo(LOGIN_ID);
            assertThat(saved.getAccountType()).isEqualTo(AccountType.KAKAO);
            assertThat(saved.getNickName()).isEqualTo("하마");
            assertThat(saved.getName()).isNull();
            assertThat(saved.getPhoneNumber()).isNull();
            assertThat(saved.getBirth()).isNull();
            assertThat(saved.getPassword()).isEqualTo("{oauth2}");
            assertThat(saved.getCreatedAt()).isEqualTo(NOW);
        }

        @Test
        @DisplayName("첫 로그인이 동시에 와서 저장이 유니크 제약에 걸리면, 먼저 저장된 회원을 새 트랜잭션에서 다시 읽어 쓴다")
        void concurrentFirstLoginReusesWinner() {
            Member winner = kakaoMember().memberId(7L).build();
            given(memberRepository.existsByLoginId(LOGIN_ID)).willReturn(false);
            given(memberRepository.saveAndFlush(any(Member.class)))
                    .willThrow(new DataIntegrityViolationException("Duplicate entry for login_id"));
            given(memberRepository.findByLoginId(LOGIN_ID)).willReturn(Optional.of(winner));

            Member result = kakaoMemberService.findOrCreate(KAKAO_ID, "하마");

            assertThat(result).isSameAs(winner);
        }
    }

    @Nested
    @DisplayName("이어받을 수 없는 기존 계정 (가로채기 방지)")
    class Conflict {

        @Test
        @DisplayName("같은 loginId 의 이메일 가입 계정(비밀번호 있음)은 409 SOCIAL_ACCOUNT_CONFLICT, 비밀번호·종류를 바꾸지 않는다")
        void emailAccountWithPasswordIsRejected() {
            Member squatter = kakaoMember().accountType(AccountType.EMAIL).password("$2a$10$attackerHash").build();
            given(memberRepository.existsByLoginId(LOGIN_ID)).willReturn(true);
            given(memberRepository.findByLoginId(LOGIN_ID)).willReturn(Optional.of(squatter));

            assertThatThrownBy(() -> kakaoMemberService.findOrCreate(KAKAO_ID, "하마"))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SOCIAL_ACCOUNT_CONFLICT)
                    .satisfies(e -> assertThat(((CustomException) e).getErrorCode().getHttpStatus())
                            .isEqualTo(HttpStatus.CONFLICT));
            assertThat(squatter.getAccountType()).isEqualTo(AccountType.EMAIL);
            assertThat(squatter.getPassword()).isEqualTo("$2a$10$attackerHash");
        }

        @Test
        @DisplayName("계정 종류가 KAKAO 여도 비밀번호가 {oauth2} 표식이 아니면 거절한다")
        void kakaoTypeWithRealPasswordIsRejected() {
            given(memberRepository.existsByLoginId(LOGIN_ID)).willReturn(true);
            given(memberRepository.findByLoginId(LOGIN_ID))
                    .willReturn(Optional.of(kakaoMember().password("$2a$10$hash").build()));

            assertThatThrownBy(() -> kakaoMemberService.findOrCreate(KAKAO_ID, "하마"))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SOCIAL_ACCOUNT_CONFLICT);
        }

        @Test
        @DisplayName("DB 정렬 규칙 때문에 대소문자만 다른 회원이 조회돼도 거절한다")
        void caseInsensitiveCollationMatchIsRejected() {
            given(memberRepository.existsByLoginId(LOGIN_ID)).willReturn(true);
            given(memberRepository.findByLoginId(LOGIN_ID))
                    .willReturn(Optional.of(kakaoMember().loginId("KAKAO_12345@OAUTH2.INTERNAL").build()));

            assertThatThrownBy(() -> kakaoMemberService.findOrCreate(KAKAO_ID, "하마"))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SOCIAL_ACCOUNT_CONFLICT);
        }
    }

    @Nested
    @DisplayName("닉네임 결정")
    class ResolveNickname {

        @ParameterizedTest(name = "[{index}] \"{0}\" → {1}")
        @CsvSource(value = {
                "하마2, 하마2",
                "'  Hippo  ', Hippo",
                "하마 로그, 카카오유저",          // 공백
                "🦛하마, 카카오유저",             // 이모지
                "열한글자닉네임입니다요, 카카오유저", // 10자 초과
                "NULL, 카카오유저"
        }, nullValues = "NULL")
        @DisplayName("규칙에 맞으면 카카오 닉네임, 아니면 기본 닉네임")
        void resolve(String kakaoNickname, String expected) {
            assertThat(KakaoMemberService.resolveNickname(kakaoNickname)).isEqualTo(expected);
        }
    }

    @Nested
    @DisplayName("기존 카카오 회원")
    class ExistingMember {

        @Test
        @DisplayName("저장하지 않고 그대로 돌려준다")
        void returnsExisting() {
            Member existing = kakaoMember().build();
            given(memberRepository.existsByLoginId(LOGIN_ID)).willReturn(true);
            given(memberRepository.findByLoginId(LOGIN_ID)).willReturn(Optional.of(existing));

            Member result = kakaoMemberService.findOrCreate(KAKAO_ID, "다른닉네임");

            assertThat(result).isSameAs(existing);
            assertThat(result.getNickName()).isEqualTo("하마");
            verify(memberRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("예전에 넣어 둔 가짜 전화번호·생년월일·이름을 지운다 (account_type 은 V11 에서 KAKAO 로 백필됨)")
        void clearsLegacyPlaceholders() {
            Member legacy = kakaoMember()
                    .name("하마").phoneNumber("01012345678").birth(LocalDate.of(2000, 1, 1))
                    .build();
            given(memberRepository.existsByLoginId(LOGIN_ID)).willReturn(true);
            given(memberRepository.findByLoginId(LOGIN_ID)).willReturn(Optional.of(legacy));

            Member result = kakaoMemberService.findOrCreate(KAKAO_ID, "하마");

            assertThat(result.getAccountType()).isEqualTo(AccountType.KAKAO);
            assertThat(result.getName()).isNull();
            assertThat(result.getPhoneNumber()).isNull();
            assertThat(result.getBirth()).isNull();
        }

        @Test
        @DisplayName("사용자가 직접 입력한 실제 값은 지우지 않는다")
        void keepsRealProfile() {
            Member member = kakaoMember()
                    .name("김하마").phoneNumber("01055556666").birth(LocalDate.of(1995, 5, 5))
                    .build();
            given(memberRepository.existsByLoginId(LOGIN_ID)).willReturn(true);
            given(memberRepository.findByLoginId(LOGIN_ID)).willReturn(Optional.of(member));

            Member result = kakaoMemberService.findOrCreate(KAKAO_ID, "하마");

            assertThat(result.getName()).isEqualTo("김하마");
            assertThat(result.getPhoneNumber()).isEqualTo("01055556666");
            assertThat(result.getBirth()).isEqualTo(LocalDate.of(1995, 5, 5));
        }
    }
}
