package com.Hamalog.service.oauth2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.Hamalog.domain.member.AccountType;
import com.Hamalog.domain.member.Member;
import com.Hamalog.repository.member.MemberRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("카카오 회원 조회·생성 서비스 테스트")
class KakaoMemberServiceTest {

    private static final long KAKAO_ID = 12345L;
    private static final String LOGIN_ID = "kakao_12345@oauth2.internal";

    @Mock
    private MemberRepository memberRepository;

    @InjectMocks
    private KakaoMemberService kakaoMemberService;

    @Nested
    @DisplayName("신규 카카오 회원")
    class NewMember {

        @Test
        @DisplayName("이름·휴대폰·생년월일 없이 KAKAO 계정으로 만든다 (가짜 값 없음)")
        void createsWithoutPlaceholderProfile() {
            // given
            given(memberRepository.findByLoginId(LOGIN_ID)).willReturn(Optional.empty());
            given(memberRepository.save(any(Member.class))).willAnswer(inv -> inv.getArgument(0));

            // when
            kakaoMemberService.findOrCreate(KAKAO_ID, "하마");

            // then
            ArgumentCaptor<Member> captor = ArgumentCaptor.forClass(Member.class);
            verify(memberRepository).save(captor.capture());
            Member saved = captor.getValue();
            assertThat(saved.getLoginId()).isEqualTo(LOGIN_ID);
            assertThat(saved.getAccountType()).isEqualTo(AccountType.KAKAO);
            assertThat(saved.getNickName()).isEqualTo("하마");
            assertThat(saved.getName()).isNull();
            assertThat(saved.getPhoneNumber()).isNull();
            assertThat(saved.getBirth()).isNull();
            assertThat(saved.getPassword()).isEqualTo("{oauth2}");
            assertThat(saved.getCreatedAt()).isNotNull();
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
            Member existing = Member.builder().memberId(1L).loginId(LOGIN_ID).nickName("하마")
                    .accountType(AccountType.KAKAO).createdAt(LocalDateTime.now()).build();
            given(memberRepository.findByLoginId(LOGIN_ID)).willReturn(Optional.of(existing));

            Member result = kakaoMemberService.findOrCreate(KAKAO_ID, "다른닉네임");

            assertThat(result).isSameAs(existing);
            assertThat(result.getNickName()).isEqualTo("하마");
            verify(memberRepository, never()).save(any());
        }

        @Test
        @DisplayName("예전에 넣어 둔 가짜 전화번호·생년월일·이름을 지우고 계정 종류를 KAKAO 로 맞춘다")
        void clearsLegacyPlaceholders() {
            Member legacy = Member.builder().memberId(1L).loginId(LOGIN_ID).nickName("하마")
                    .name("하마").phoneNumber("01012345678").birth(LocalDate.of(2000, 1, 1))
                    .createdAt(LocalDateTime.now()).build(); // account_type 백필 전: EMAIL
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
            Member member = Member.builder().memberId(1L).loginId(LOGIN_ID).nickName("하마")
                    .accountType(AccountType.KAKAO)
                    .name("김하마").phoneNumber("01055556666").birth(LocalDate.of(1995, 5, 5))
                    .createdAt(LocalDateTime.now()).build();
            given(memberRepository.findByLoginId(LOGIN_ID)).willReturn(Optional.of(member));

            Member result = kakaoMemberService.findOrCreate(KAKAO_ID, "하마");

            assertThat(result.getName()).isEqualTo("김하마");
            assertThat(result.getPhoneNumber()).isEqualTo("01055556666");
            assertThat(result.getBirth()).isEqualTo(LocalDate.of(1995, 5, 5));
        }
    }
}
