package com.Hamalog.service.auth;

import com.Hamalog.config.TermsProperties;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.member.MemberConsent;
import com.Hamalog.domain.member.TermsRevisions;
import com.Hamalog.dto.auth.request.ConsentUpdateRequest;
import com.Hamalog.dto.auth.request.TermsAgreementRequest;
import com.Hamalog.dto.auth.response.MemberConsentResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.member.MemberNotFoundException;
import com.Hamalog.exception.validation.InvalidInputException;
import com.Hamalog.repository.member.MemberConsentRepository;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.security.consent.TermsConsentCache;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 회원 약관 동의 서비스
 *
 * <p>회원가입·약관 동의(소셜 가입 후, 약관 개정 후)·선택 동의 변경을 처리하고,
 * 로그인·프로필 응답에 들어갈 동의 상태를 계산한다.
 *
 * @see MemberConsent
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class MemberConsentService {

    private final MemberConsentRepository memberConsentRepository;
    private final MemberRepository memberRepository;
    private final TermsProperties termsProperties;
    private final TermsConsentCache termsConsentCache;
    private final Clock clock;

    /**
     * 회원의 동의 상태 조회 (동의 기록이 없으면 termsAgreedAt=null, termsConsentRequired=true)
     */
    public MemberConsentResponse getConsent(Long memberId) {
        MemberConsent consent = memberConsentRepository.findByMember_MemberId(memberId).orElse(null);
        return MemberConsentResponse.from(consent, termsProperties.getVersion());
    }

    /**
     * 앱이 약관 화면을 띄워야 하는지 (동의한 적 없거나, 동의한 버전이 현재 버전과 다름)
     */
    public boolean isTermsConsentRequired(Long memberId) {
        return memberConsentRepository.findByMember_MemberId(memberId)
                .map(consent -> !consent.isAgreedTo(termsProperties.getVersion()))
                .orElse(true);
    }

    /**
     * 약관 동의 기록 (POST /member/terms). 소셜(Google) 가입 후 첫 동의, 약관 개정 후 재동의에 쓴다.
     *
     * @throws CustomException TERMS_REQUIRED_NOT_AGREED, TERMS_VERSION_MISMATCH
     */
    @Transactional(rollbackFor = {Exception.class})
    public MemberConsentResponse agreeTerms(Long memberId, TermsAgreementRequest request) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(MemberNotFoundException::new);
        MemberConsent consent = recordConsent(member, request);
        log.info("[CONSENT] 약관 동의 기록 - memberId: {}, version: {}", memberId, consent.getTermsVersion());
        return MemberConsentResponse.from(consent, termsProperties.getVersion());
    }

    /**
     * 회원가입과 같은 트랜잭션에서 동의를 기록한다. 검증에 실패하면 예외로 가입까지 롤백된다.
     *
     * @throws CustomException TERMS_REQUIRED_NOT_AGREED, TERMS_VERSION_MISMATCH
     */
    @Transactional(rollbackFor = {Exception.class})
    public MemberConsent recordConsent(Member member, TermsAgreementRequest request) {
        return recordConsent(member, request, "");
    }

    /**
     * {@link #recordConsent(Member, TermsAgreementRequest)} - 필수 항목 누락·false 의 violations 필드 이름 앞에 붙일 경로를 준다
     * (회원가입은 본문의 {@code agreements} 아래라 {@code "agreements."}).
     */
    @Transactional(rollbackFor = {Exception.class})
    public MemberConsent recordConsent(Member member, TermsAgreementRequest request, String violationPath) {
        LocalDateTime now = LocalDateTime.now(clock);
        MemberConsent consent = memberConsentRepository.findByMember_MemberId(member.getMemberId())
                .orElse(null);

        // 새로 동의받아야 하는 항목만 확인·기록한다. 이미 동의한 항목은 기존 동의 시각을 유지
        // (사용자가 보지 않은 화면 기준으로 동의 시각이 다시 찍히지 않게).
        List<String> missing = TermsRevisions.missingConsents(
                consent == null ? null : consent.getTermsVersion(), termsProperties.getVersion());
        validateAgreement(request, missing, violationPath);

        if (consent == null) {
            consent = new MemberConsent(member, request.version(), now);
        }
        consent.agreeRequiredTerms(request.version(), missing, now);

        // optional 을 생략하면 기존 선택 동의를 그대로 둔다 (새 동의면 전부 미동의)
        TermsAgreementRequest.OptionalTerms optional = request.optional();
        if (optional != null) {
            consent.updateOptionalConsents(
                    optional.nightNotification(), optional.marketing(), optional.marketingThirdParty(), now);
        }
        MemberConsent saved = memberConsentRepository.save(consent);
        // 건강 기록 쓰기 차단(TermsConsentInterceptor)이 커밋 뒤 바로 풀리게
        termsConsentCache.markAgreedAfterCommit(member.getMemberId());
        return saved;
    }

    /**
     * 선택 동의 변경 (PUT /member/consents). 필수 약관에 동의한 회원만 바꿀 수 있다.
     *
     * @throws CustomException NO_CONSENT_UPDATE_DATA(바꿀 항목 없음), TERMS_NOT_AGREED(필수 약관 미동의)
     */
    @Transactional(rollbackFor = {Exception.class})
    public MemberConsentResponse updateOptionalConsents(Long memberId, ConsentUpdateRequest request) {
        if (request.hasNoUpdates()) {
            throw new CustomException(ErrorCode.NO_CONSENT_UPDATE_DATA);
        }
        MemberConsent consent = memberConsentRepository.findByMember_MemberId(memberId)
                .orElseThrow(ErrorCode.TERMS_NOT_AGREED::toException);

        consent.updateOptionalConsents(
                request.nightNotification(), request.marketing(), request.marketingThirdParty(), LocalDateTime.now(clock));
        log.info("[CONSENT] 선택 동의 변경 - memberId: {}", memberId);
        return MemberConsentResponse.from(consent, termsProperties.getVersion());
    }

    /**
     * 새로 동의받아야 하는 필수 항목(missing)이 모두 true + 현재 약관 버전인지 확인.
     *
     * <p>빠졌거나 false 인 항목은 {@code 400 INVALID_INPUT} + {@code violations["{경로}required.{항목}"]} (요청 검증의 @AssertTrue 와
     * 같은 메시지). 예전에는 false 만 violations 가 있고 빠진 항목은 violations 없는 TERMS_REQUIRED_NOT_AGREED 였다.
     * 이미 동의한 항목은 보내지 않아도 된다 (재동의는 missingConsents 만). required 자체가 없는 호출(요청 검증을 거치지 않음)은
     * TERMS_REQUIRED_NOT_AGREED.
     */
    private void validateAgreement(TermsAgreementRequest request, List<String> missing, String violationPath) {
        if (request == null || request.required() == null) {
            throw new CustomException(ErrorCode.TERMS_REQUIRED_NOT_AGREED);
        }
        if (!termsProperties.getVersion().equals(request.version())) {
            throw new CustomException(ErrorCode.TERMS_VERSION_MISMATCH);
        }
        Map<String, String> violations = new LinkedHashMap<>();
        for (String item : missing) {
            if (!Boolean.TRUE.equals(request.required().valueOf(item))) {
                violations.put(violationPath + "required." + item, TermsAgreementRequest.RequiredTerms.messageOf(item));
            }
        }
        if (!violations.isEmpty()) {
            throw new InvalidInputException(ErrorCode.INVALID_INPUT, violations);
        }
    }
}
