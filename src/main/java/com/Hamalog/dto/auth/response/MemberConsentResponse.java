package com.Hamalog.dto.auth.response;

import com.Hamalog.domain.member.MemberConsent;
import com.Hamalog.domain.member.TermsRevisions;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 회원 약관 동의 상태 (POST /member/terms, PUT /member/consents 응답, 프로필 응답에도 같은 값이 들어간다)
 */
@Schema(description = "약관 동의 상태")
public record MemberConsentResponse(
        @Schema(description = "동의한 필수 약관 버전 (동의한 적 없으면 null)", example = "v2")
        String termsVersion,

        @Schema(description = "필수 약관 동의 시각 (null = 동의한 적 없음)", example = "2026-11-29T10:00:00")
        LocalDateTime termsAgreedAt,

        @Schema(description = "약관 화면을 띄워야 하는지 (동의한 적 없거나 약관이 개정됨)", example = "false")
        boolean termsConsentRequired,

        @Schema(description = "현재 시행 중인 필수 약관 버전 (재동의 요청의 version 에 그대로 쓴다)", example = "v2")
        String currentTermsVersion,

        @Schema(description = "새로 동의받아야 하는 필수 항목 (최신이면 빈 배열). 재동의 화면은 이 항목만 보여준다. "
                + "값: ageOver14 · termsOfService · privacyPolicy · sensitiveInfo", example = "[\"sensitiveInfo\"]")
        List<String> missingConsents,

        @Schema(description = "선택 동의 상태")
        OptionalConsents optionalConsents
) {

    @Schema(description = "선택 동의 항목 하나의 상태")
    public record ConsentStatus(
            @Schema(description = "동의 여부", example = "true")
            boolean agreed,

            @Schema(description = "동의 시각 (미동의면 null)", example = "2026-11-29T10:00:00")
            LocalDateTime agreedAt
    ) {
        static ConsentStatus from(LocalDateTime agreedAt) {
            return new ConsentStatus(agreedAt != null, agreedAt);
        }
    }

    @Schema(description = "선택 동의 3개")
    public record OptionalConsents(
            @Schema(description = "야간(21시 이후) 알림 수신") ConsentStatus nightNotification,
            @Schema(description = "홍보 및 마케팅 이용") ConsentStatus marketing,
            @Schema(description = "마케팅 목적 개인정보 제3자 제공") ConsentStatus marketingThirdParty
    ) {}

    /**
     * @param consent             회원의 동의 기록 (없으면 null)
     * @param currentTermsVersion 현재 시행 중인 약관 버전
     */
    public static MemberConsentResponse from(MemberConsent consent, String currentTermsVersion) {
        if (consent == null) {
            ConsentStatus none = ConsentStatus.from(null);
            return new MemberConsentResponse(null, null, true, currentTermsVersion,
                    TermsRevisions.missingConsents(null, currentTermsVersion), new OptionalConsents(none, none, none));
        }
        return new MemberConsentResponse(
                consent.getTermsVersion(),
                consent.getTermsAgreedAt(),
                !consent.isAgreedTo(currentTermsVersion),
                currentTermsVersion,
                TermsRevisions.missingConsents(consent.getTermsVersion(), currentTermsVersion),
                new OptionalConsents(
                        ConsentStatus.from(consent.getNightNotificationAgreedAt()),
                        ConsentStatus.from(consent.getMarketingAgreedAt()),
                        ConsentStatus.from(consent.getMarketingThirdPartyAgreedAt())
                )
        );
    }
}
