package com.Hamalog.dto.auth.response;

import com.Hamalog.domain.member.AccountType;
import com.Hamalog.domain.member.Member;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Schema(description = "회원 프로필 응답")
public record MemberProfileResponse(
        @Schema(description = "회원 ID", example = "1")
        Long memberId,

        @Schema(description = "로그인 ID (이메일). 소셜 계정(GOOGLE, 예전 KAKAO·APPLE)은 내부 식별자(…@oauth2.internal)라 화면에 보여주지 않는다", example = "user@example.com")
        String loginId,

        @Schema(description = "계정 종류 (EMAIL: 이메일 가입, GOOGLE: Google 로그인, KAKAO·APPLE: 제거된 예전 소셜 로그인 - 새로 로그인할 수 없음)", example = "EMAIL")
        AccountType accountType,

        @Schema(description = "계정 이메일. EMAIL=loginId, GOOGLE=Google 계정 이메일(가입 때 값), APPLE=Apple 이 준 이메일(없으면 null), KAKAO=null",
                example = "user@example.com")
        String email,

        @Schema(description = "이름 (이메일 가입은 필수, 소셜 계정은 그 계정이 준 이름 또는 null)", example = "홍길동")
        String name,

        @Schema(description = "닉네임", example = "길동이")
        String nickName,

        @Schema(description = "전화번호 (소셜 계정은 null - 받지 않는다)", example = "01012345678")
        String phoneNumber,

        @Schema(description = "생년월일 (소셜 계정은 null - 받지 않는다)", example = "1990-01-01")
        LocalDate birth,

        @Schema(description = "가입일시", example = "2025-01-01T12:00:00")
        LocalDateTime createdAt,

        @Schema(description = "동의한 필수 약관 버전 (동의한 적 없으면 null)", example = "v2")
        String termsVersion,

        @Schema(description = "필수 약관 동의 시각. null 이면 동의한 적 없음 → 앱이 첫 진입 때 약관 화면을 띄운다",
                example = "2026-11-29T10:00:00")
        LocalDateTime termsAgreedAt,

        @Schema(description = "약관 화면을 띄워야 하는지 (동의한 적 없거나 약관이 개정됨)", example = "false")
        boolean termsConsentRequired,

        @Schema(description = "현재 시행 중인 필수 약관 버전", example = "v2")
        String currentTermsVersion,

        @Schema(description = "새로 동의받아야 하는 필수 항목 (최신이면 빈 배열) — 재동의 화면용", example = "[\"sensitiveInfo\"]")
        java.util.List<String> missingConsents,

        @Schema(description = "선택 동의 상태 (야간 알림·홍보/마케팅·마케팅 제3자 제공)")
        MemberConsentResponse.OptionalConsents optionalConsents
) {
    public static MemberProfileResponse from(Member member, MemberConsentResponse consent) {
        return new MemberProfileResponse(
                member.getMemberId(),
                member.getLoginId(),
                member.getAccountType(),
                member.getAccountType() == AccountType.EMAIL ? member.getLoginId() : member.getEmail(),
                member.getName(),
                member.getNickName(),
                member.getPhoneNumber(),
                member.getBirth(),
                member.getCreatedAt(),
                consent.termsVersion(),
                consent.termsAgreedAt(),
                consent.termsConsentRequired(),
                consent.currentTermsVersion(),
                consent.missingConsents(),
                consent.optionalConsents()
        );
    }
}
