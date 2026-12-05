package com.Hamalog.service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.auth.request.SignupRequest;
import com.Hamalog.dto.auth.request.TermsAgreementFixtures;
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
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
@DisplayName("MemberRegistrationService 테스트")
class MemberRegistrationServiceTest {

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private MemberConsentService memberConsentService;

    /** 업무 시각은 주입받은 Clock 으로 읽는다 */
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);

    @Spy
    private Clock clock = Clock.fixed(NOW.atZone(ZoneId.of("Asia/Seoul")).toInstant(), ZoneId.of("Asia/Seoul"));

    @InjectMocks
    private MemberRegistrationService memberRegistrationService;

    private SignupRequest validSignupRequest;

    @BeforeEach
    void setUp() {
        validSignupRequest = new SignupRequest(
            "test@example.com",
            "password123",
            "홍길동",
            "길동이",
            "01012345678",
            LocalDate.of(1990, 1, 1),
            TermsAgreementFixtures.requiredOnly()
        );
    }

    @Nested
    @DisplayName("회원가입 테스트")
    class RegisterMemberTest {

        @Test
        @DisplayName("회원가입 성공 - 새 회원이 정상적으로 저장된다")
        void registerMember_Success() {
            // given
            given(memberRepository.findByLoginId(validSignupRequest.loginId()))
                .willReturn(Optional.empty());
            given(passwordEncoder.encode(validSignupRequest.password()))
                .willReturn("encodedPassword");

            // when
            memberRegistrationService.registerMember(validSignupRequest);

            // then
            ArgumentCaptor<Member> memberCaptor = ArgumentCaptor.forClass(Member.class);
            verify(memberRepository).save(memberCaptor.capture());

            Member savedMember = memberCaptor.getValue();
            assertThat(savedMember.getLoginId()).isEqualTo(validSignupRequest.loginId());
            assertThat(savedMember.getName()).isEqualTo(validSignupRequest.name());
            assertThat(savedMember.getNickName()).isEqualTo(validSignupRequest.nickName());
            assertThat(savedMember.getPhoneNumber()).isEqualTo(validSignupRequest.phoneNumber());
            assertThat(savedMember.getBirth()).isEqualTo(validSignupRequest.birth());
            assertThat(savedMember.getPassword()).isEqualTo("encodedPassword");
            assertThat(savedMember.getCreatedAt()).isEqualTo(NOW);
        }

        @Test
        @DisplayName("회원가입 시 약관 동의를 같은 트랜잭션에서 기록한다")
        void registerMember_RecordsConsent() {
            // given
            given(memberRepository.findByLoginId(validSignupRequest.loginId())).willReturn(Optional.empty());
            given(passwordEncoder.encode(any())).willReturn("encodedPassword");

            // when
            memberRegistrationService.registerMember(validSignupRequest);

            // then
            ArgumentCaptor<Member> memberCaptor = ArgumentCaptor.forClass(Member.class);
            verify(memberRepository).save(memberCaptor.capture());
            verify(memberConsentService).recordConsent(memberCaptor.getValue(), validSignupRequest.agreements(), "agreements.");
            assertThat(memberCaptor.getValue().getAccountType()).isEqualTo(com.Hamalog.domain.member.AccountType.EMAIL);
        }

        @Test
        @DisplayName("회원가입 실패 - 약관 검증 실패 예외는 그대로 전달된다 (트랜잭션 롤백)")
        void registerMember_ConsentFails_Propagates() {
            // given
            given(memberRepository.findByLoginId(validSignupRequest.loginId())).willReturn(Optional.empty());
            given(passwordEncoder.encode(any())).willReturn("encodedPassword");
            org.mockito.Mockito.doThrow(new CustomException(ErrorCode.TERMS_VERSION_MISMATCH))
                .when(memberConsentService).recordConsent(any(), any(), any());

            // when & then
            assertThatThrownBy(() -> memberRegistrationService.registerMember(validSignupRequest))
                .isInstanceOf(CustomException.class)
                .hasMessage(ErrorCode.TERMS_VERSION_MISMATCH.getMessage());
        }

        @Test
        @DisplayName("회원가입 실패 - 중복된 로그인 ID로 예외 발생")
        void registerMember_DuplicateLoginId_ThrowsException() {
            // given
            Member existingMember = Member.builder()
                .loginId(validSignupRequest.loginId())
                .build();
            given(memberRepository.findByLoginId(validSignupRequest.loginId()))
                .willReturn(Optional.of(existingMember));

            // when & then
            assertThatThrownBy(() -> memberRegistrationService.registerMember(validSignupRequest))
                .isInstanceOf(CustomException.class)
                .hasMessage(ErrorCode.DUPLICATE_MEMBER.getMessage());

            verify(memberRepository, never()).save(any());
        }

        @Test
        @DisplayName("회원가입 시 비밀번호가 암호화되어 저장된다")
        void registerMember_PasswordIsEncrypted() {
            // given
            String plainPassword = "password123";
            String encodedPassword = "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";

            given(memberRepository.findByLoginId(validSignupRequest.loginId()))
                .willReturn(Optional.empty());
            given(passwordEncoder.encode(plainPassword))
                .willReturn(encodedPassword);

            // when
            memberRegistrationService.registerMember(validSignupRequest);

            // then
            verify(passwordEncoder).encode(plainPassword);

            ArgumentCaptor<Member> memberCaptor = ArgumentCaptor.forClass(Member.class);
            verify(memberRepository).save(memberCaptor.capture());

            Member savedMember = memberCaptor.getValue();
            assertThat(savedMember.getPassword()).isEqualTo(encodedPassword);
            assertThat(savedMember.getPassword()).isNotEqualTo(plainPassword);
        }

        @Test
        @DisplayName("회원가입 시 PasswordEncoder.encode()가 호출된다")
        void registerMember_PasswordEncoderCalled() {
            // given
            given(memberRepository.findByLoginId(validSignupRequest.loginId()))
                .willReturn(Optional.empty());
            given(passwordEncoder.encode(any()))
                .willReturn("encodedPassword");

            // when
            memberRegistrationService.registerMember(validSignupRequest);

            // then
            verify(passwordEncoder).encode(validSignupRequest.password());
        }
    }

    @Nested
    @DisplayName("이메일 가입 여부 확인")
    class CheckLoginIdExistsTest {

        @Test
        @DisplayName("저장소 결과를 그대로 exists 로 돌려준다")
        void checkLoginIdExists() {
            given(memberRepository.existsByLoginId("a@b.com")).willReturn(true);
            given(memberRepository.existsByLoginId("new@b.com")).willReturn(false);

            assertThat(memberRegistrationService.checkLoginIdExists("a@b.com").exists()).isTrue();
            assertThat(memberRegistrationService.checkLoginIdExists("new@b.com").exists()).isFalse();
        }

        @Test
        @DisplayName("소셜 로그인 내부 도메인은 400 RESERVED_EMAIL_DOMAIN (저장소를 보지 않는다)")
        void reservedDomainRejected() {
            assertThatThrownBy(() -> memberRegistrationService.checkLoginIdExists("kakao_1@OAuth2.Internal"))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.RESERVED_EMAIL_DOMAIN);
            verify(memberRepository, never()).existsByLoginId(any());
        }
    }

    @Nested
    @DisplayName("소셜 로그인 내부 도메인 가입 차단 (Google·예전 카카오·Apple 계정 가로채기 방지)")
    class ReservedSocialDomainTest {

        @org.junit.jupiter.params.ParameterizedTest(name = "[{index}] {0}")
        @org.junit.jupiter.params.provider.ValueSource(strings = {
                "kakao_123@oauth2.internal",
                "KAKAO_123@OAUTH2.INTERNAL",
                "apple_001.abc.0123@oauth2.internal",
                "google_109876543210987654321@oauth2.internal",
                "GOOGLE_109876543210987654321@OAuth2.Internal",
                "x@sub.oauth2.internal",
                "kakao_123@oauth2.internal.",
                "kakao_123@oauth2.ínternal",          // 악센트 (MySQL unicode_ci 는 같은 값으로 본다)
                "kakao_123@oauth2.inter​nal"      // 폭 없는 공백
        })
        @DisplayName("가입을 400 RESERVED_EMAIL_DOMAIN 으로 거절하고 저장하지 않는다")
        void signupRejected(String loginId) {
            SignupRequest request = new SignupRequest(loginId, "Password1!", "홍길동", "길동이", "01012345678",
                    LocalDate.of(1990, 1, 1), TermsAgreementFixtures.requiredOnly());

            assertThatThrownBy(() -> memberRegistrationService.registerMember(request))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.RESERVED_EMAIL_DOMAIN);
            verify(memberRepository, never()).save(any());
        }

        @Test
        @DisplayName("비슷하지만 다른 도메인(oauth2.internal.example.com, oauth2internal.com)은 막지 않는다")
        void lookalikeDomainsAllowed() {
            assertThat(com.Hamalog.security.LoginIds.isReservedSocialLoginId("a@oauth2.internal.example.com")).isFalse();
            assertThat(com.Hamalog.security.LoginIds.isReservedSocialLoginId("a@oauth2internal.com")).isFalse();
            assertThat(com.Hamalog.security.LoginIds.isReservedSocialLoginId("no-at-sign")).isFalse();
        }
    }

    @Nested
    @DisplayName("다양한 입력값 테스트")
    class EdgeCaseTest {

        @Test
        @DisplayName("최소 길이 이름으로 회원가입 성공")
        void registerMember_MinLengthName_Success() {
            // given
            SignupRequest request = new SignupRequest(
                "test2@example.com",
                "password123",
                "홍",  // 최소 길이 이름
                "닉",
                "01012345678",
                LocalDate.of(1990, 1, 1),
                TermsAgreementFixtures.requiredOnly()
            );

            given(memberRepository.findByLoginId(request.loginId()))
                .willReturn(Optional.empty());
            given(passwordEncoder.encode(request.password()))
                .willReturn("encodedPassword");

            // when
            memberRegistrationService.registerMember(request);

            // then
            ArgumentCaptor<Member> memberCaptor = ArgumentCaptor.forClass(Member.class);
            verify(memberRepository).save(memberCaptor.capture());

            Member savedMember = memberCaptor.getValue();
            assertThat(savedMember.getName()).isEqualTo("홍");
        }

        @Test
        @DisplayName("생년월일이 과거 날짜일 때 회원가입 성공")
        void registerMember_PastBirthDate_Success() {
            // given
            SignupRequest request = new SignupRequest(
                "test3@example.com",
                "password123",
                "테스트",
                "테스터",
                "01012345678",
                LocalDate.of(1950, 1, 1),  // 과거 날짜
                TermsAgreementFixtures.requiredOnly()
            );

            given(memberRepository.findByLoginId(request.loginId()))
                .willReturn(Optional.empty());
            given(passwordEncoder.encode(request.password()))
                .willReturn("encodedPassword");

            // when
            memberRegistrationService.registerMember(request);

            // then
            ArgumentCaptor<Member> memberCaptor = ArgumentCaptor.forClass(Member.class);
            verify(memberRepository).save(memberCaptor.capture());

            Member savedMember = memberCaptor.getValue();
            assertThat(savedMember.getBirth()).isEqualTo(LocalDate.of(1950, 1, 1));
        }
    }
}
