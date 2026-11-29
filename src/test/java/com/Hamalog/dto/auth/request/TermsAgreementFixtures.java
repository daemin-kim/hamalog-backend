package com.Hamalog.dto.auth.request;

/**
 * 테스트용 약관 동의 값 (서버 기본 약관 버전 v1 기준)
 */
public final class TermsAgreementFixtures {

    public static final String CURRENT_VERSION = "v2";

    private TermsAgreementFixtures() {
    }

    /** 필수 3개 동의, 선택은 모두 미동의 */
    public static TermsAgreementRequest requiredOnly() {
        return new TermsAgreementRequest(
                new TermsAgreementRequest.RequiredTerms(true, true, true, true),
                new TermsAgreementRequest.OptionalTerms(false, false, false),
                CURRENT_VERSION);
    }

    /** 필수 3개 + 선택 3개 모두 동의 */
    public static TermsAgreementRequest all() {
        return new TermsAgreementRequest(
                new TermsAgreementRequest.RequiredTerms(true, true, true, true),
                new TermsAgreementRequest.OptionalTerms(true, true, true),
                CURRENT_VERSION);
    }
}
