package com.Hamalog.service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.Hamalog.config.TermsProperties;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.member.MemberConsent;
import com.Hamalog.dto.auth.request.ConsentUpdateRequest;
import com.Hamalog.dto.auth.request.TermsAgreementFixtures;
import com.Hamalog.dto.auth.request.TermsAgreementRequest;
import com.Hamalog.dto.auth.response.MemberConsentResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.repository.member.MemberConsentRepository;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.security.consent.TermsConsentCache;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("회원 약관 동의 서비스 테스트")
class MemberConsentServiceTest {

    private static final Long MEMBER_ID = 1L;
    /** 동의 시각은 주입받은 Clock 으로 찍는다 */
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);
    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    @Mock
    private MemberConsentRepository memberConsentRepository;

    @Mock
    private MemberRepository memberRepository;

    private TermsProperties termsProperties;
    private TermsConsentCache termsConsentCache;
    private MemberConsentService service;
    private Member member;

    @BeforeEach
    void setUp() {
        termsProperties = new TermsProperties();
        termsProperties.setVersion("v2");
        termsConsentCache = new TermsConsentCache(termsProperties);
        service = new MemberConsentService(memberConsentRepository, memberRepository, termsProperties, termsConsentCache,
                Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE));
        member = Member.builder().memberId(MEMBER_ID).loginId("kakao_1@oauth2.internal").nickName("하마").build();
    }

    private void saveReturnsArgument() {
        given(memberConsentRepository.save(any(MemberConsent.class))).willAnswer(inv -> inv.getArgument(0));
    }

    @Nested
    @DisplayName("약관 동의 기록")
    class AgreeTerms {

        @Test
        @DisplayName("성공: 처음 동의하면 버전·시각·선택 동의를 저장하고 더 이상 약관 화면이 필요 없다")
        void firstAgreement() {
            given(memberRepository.findById(MEMBER_ID)).willReturn(Optional.of(member));
            given(memberConsentRepository.findByMember_MemberId(MEMBER_ID)).willReturn(Optional.empty());
            saveReturnsArgument();
            TermsAgreementRequest request = new TermsAgreementRequest(
                    new TermsAgreementRequest.RequiredTerms(true, true, true, true),
                    new TermsAgreementRequest.OptionalTerms(true, false, true), "v2");

            MemberConsentResponse response = service.agreeTerms(MEMBER_ID, request);

            assertThat(response.termsVersion()).isEqualTo("v2");
            assertThat(response.termsAgreedAt()).isEqualTo(NOW);
            assertThat(response.termsConsentRequired()).isFalse();
            assertThat(response.optionalConsents().nightNotification().agreed()).isTrue();
            assertThat(response.optionalConsents().nightNotification().agreedAt()).isNotNull();
            assertThat(response.optionalConsents().marketing().agreed()).isFalse();
            assertThat(response.optionalConsents().marketing().agreedAt()).isNull();
            assertThat(response.optionalConsents().marketingThirdParty().agreed()).isTrue();
            // 건강 기록 쓰기 차단 캐시가 바로 풀린다 (트랜잭션 밖이라 즉시)
            assertThat(termsConsentCache.isKnownAgreed(MEMBER_ID)).isTrue();
        }

        @Test
        @DisplayName("실패: 필요한 필수 약관이 false 거나 빠지면 400 INVALID_INPUT + violations (항목마다), 저장하지 않는다")
        void requiredNotAgreed() {
            given(memberRepository.findById(MEMBER_ID)).willReturn(Optional.of(member));
            TermsAgreementRequest request = new TermsAgreementRequest(
                    new TermsAgreementRequest.RequiredTerms(true, false, true, null), null, "v2");

            assertThatThrownBy(() -> service.agreeTerms(MEMBER_ID, request))
                    .isInstanceOfSatisfying(com.Hamalog.exception.validation.InvalidInputException.class, e -> {
                        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_INPUT);
                        assertThat(e.getViolations()).containsOnlyKeys("required.termsOfService", "required.sensitiveInfo")
                                .containsEntry("required.sensitiveInfo", "건강 정보 처리에 동의해 주세요.");
                    });
            verify(memberConsentRepository, never()).save(any());
        }

        @Test
        @DisplayName("실패: 서버 약관 버전과 다르면 TERMS_VERSION_MISMATCH")
        void versionMismatch() {
            given(memberRepository.findById(MEMBER_ID)).willReturn(Optional.of(member));
            TermsAgreementRequest request = new TermsAgreementRequest(
                    new TermsAgreementRequest.RequiredTerms(true, true, true, true), null, "v0");

            assertThatThrownBy(() -> service.agreeTerms(MEMBER_ID, request))
                    .isInstanceOf(CustomException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.TERMS_VERSION_MISMATCH);
        }

        @Test
        @DisplayName("약관 개정 후 재동의: 버전을 올리고, optional 을 생략하면 기존 선택 동의를 유지한다")
        void reAgreementKeepsOptionalWhenOmitted() {
            LocalDateTime earlier = LocalDateTime.of(2026, 1, 1, 9, 0);
            MemberConsent old = new MemberConsent(member, "v0", earlier);
            old.updateOptionalConsents(true, null, null, earlier);
            given(memberRepository.findById(MEMBER_ID)).willReturn(Optional.of(member));
            given(memberConsentRepository.findByMember_MemberId(MEMBER_ID)).willReturn(Optional.of(old));
            saveReturnsArgument();

            MemberConsentResponse response = service.agreeTerms(MEMBER_ID,
                    new TermsAgreementRequest(new TermsAgreementRequest.RequiredTerms(true, true, true, true), null, "v2"));

            assertThat(response.termsVersion()).isEqualTo("v2");
            assertThat(response.termsAgreedAt()).isAfter(earlier);
            assertThat(response.termsConsentRequired()).isFalse();
            assertThat(response.optionalConsents().nightNotification().agreedAt()).isEqualTo(earlier);
        }
    }

    @Nested
    @DisplayName("약관 화면 필요 여부")
    class ConsentRequired {

        @Test
        @DisplayName("동의 기록이 없으면 필요 (카카오 가입 직후·예전 회원)")
        void noRecord() {
            given(memberConsentRepository.findByMember_MemberId(MEMBER_ID)).willReturn(Optional.empty());

            assertThat(service.isTermsConsentRequired(MEMBER_ID)).isTrue();
            assertThat(service.getConsent(MEMBER_ID).termsAgreedAt()).isNull();
        }

        @Test
        @DisplayName("동의한 버전이 현재 버전과 다르면 필요, 같으면 불필요")
        void versionCompared() {
            given(memberConsentRepository.findByMember_MemberId(MEMBER_ID))
                    .willReturn(Optional.of(new MemberConsent(member, "v2", LocalDateTime.now())));

            assertThat(service.isTermsConsentRequired(MEMBER_ID)).isFalse();

            termsProperties.setVersion("v3");
            assertThat(service.isTermsConsentRequired(MEMBER_ID)).isTrue();
        }
    }

    @Nested
    @DisplayName("선택 동의 변경")
    class UpdateOptional {

        @Test
        @DisplayName("성공: 보낸 항목만 바뀌고, 철회하면 동의 시각이 지워진다")
        void partialUpdate() {
            LocalDateTime earlier = LocalDateTime.of(2026, 1, 1, 9, 0);
            MemberConsent consent = new MemberConsent(member, "v2", earlier);
            consent.updateOptionalConsents(true, true, null, earlier);
            given(memberConsentRepository.findByMember_MemberId(MEMBER_ID)).willReturn(Optional.of(consent));

            MemberConsentResponse response = service.updateOptionalConsents(MEMBER_ID,
                    new ConsentUpdateRequest(null, false, true));

            assertThat(response.optionalConsents().nightNotification().agreedAt()).isEqualTo(earlier); // 그대로
            assertThat(response.optionalConsents().marketing().agreed()).isFalse();                   // 철회
            assertThat(response.optionalConsents().marketing().agreedAt()).isNull();
            assertThat(response.optionalConsents().marketingThirdParty().agreed()).isTrue();           // 새로 동의
            assertThat(response.optionalConsents().marketingThirdParty().agreedAt()).isAfter(earlier);
        }

        @Test
        @DisplayName("실패: 필수 약관에 동의한 적 없으면 TERMS_NOT_AGREED")
        void withoutRequiredConsent() {
            given(memberConsentRepository.findByMember_MemberId(MEMBER_ID)).willReturn(Optional.empty());

            assertThatThrownBy(() -> service.updateOptionalConsents(MEMBER_ID, new ConsentUpdateRequest(true, null, null)))
                    .isInstanceOf(CustomException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.TERMS_NOT_AGREED);
        }

        @Test
        @DisplayName("실패: 바꿀 항목이 없으면 NO_CONSENT_UPDATE_DATA")
        void noUpdates() {
            assertThatThrownBy(() -> service.updateOptionalConsents(MEMBER_ID, new ConsentUpdateRequest(null, null, null)))
                    .isInstanceOf(CustomException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.NO_CONSENT_UPDATE_DATA);
        }
    }

    @Test
    @DisplayName("회원가입용 recordConsent 는 같은 규칙으로 검증한다")
    void recordConsentValidates() {
        assertThatThrownBy(() -> service.recordConsent(member,
                new TermsAgreementRequest(new TermsAgreementRequest.RequiredTerms(false, true, true, true), null, "v2"),
                "agreements."))
                .isInstanceOfSatisfying(com.Hamalog.exception.validation.InvalidInputException.class, e ->
                        assertThat(e.getViolations()).containsOnlyKeys("agreements.required.ageOver14"));

        given(memberConsentRepository.findByMember_MemberId(MEMBER_ID)).willReturn(Optional.empty());
        saveReturnsArgument();
        MemberConsent saved = service.recordConsent(member, TermsAgreementFixtures.requiredOnly());
        assertThat(saved.getMember()).isSameAs(member);
        assertThat(saved.getNightNotificationAgreedAt()).isNull();
    }
}
