package com.Hamalog.dto.auth.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 약관 동의 (회원가입 요청의 agreements, POST /member/terms 본문 공통)
 */
@Schema(description = "약관 동의")
public record TermsAgreementRequest(
        @Schema(description = "필수 약관 4개. 모두 true 여야 한다", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "{terms.required.notNull}")
        @Valid
        RequiredTerms required,

        @Schema(description = "선택 동의 3개. 생략하면 회원가입은 모두 미동의, 재동의는 기존 선택 동의 유지")
        @Valid
        OptionalTerms optional,

        @Schema(description = "동의한 약관 버전 (서버 hamalog.terms.version 과 같아야 한다)", example = "v1",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "{terms.version.notBlank}")
        @Size(max = 20, message = "{terms.version.size}")
        String version
) {

    @Schema(description = "필수 약관 동의")
    public record RequiredTerms(
            @Schema(description = "(필수) 만 14세 이상입니다", example = "true")
            @AssertTrue(message = "{terms.ageOver14.assertTrue}")
            boolean ageOver14,

            @Schema(description = "(필수) 서비스 이용약관 동의", example = "true")
            @AssertTrue(message = "{terms.termsOfService.assertTrue}")
            boolean termsOfService,

            @Schema(description = "(필수) 개인정보 수집·이용 동의", example = "true")
            @AssertTrue(message = "{terms.privacyPolicy.assertTrue}")
            boolean privacyPolicy,

            @Schema(description = "(필수) 건강 정보(민감정보) 처리 동의 — 개인정보보호법 제23조, 일반 수집·이용 동의와 별도",
                    example = "true")
            @AssertTrue(message = "{terms.sensitiveInfo.assertTrue}")
            boolean sensitiveInfo
    ) {
        public boolean allAgreed() {
            return ageOver14 && termsOfService && privacyPolicy && sensitiveInfo;
        }
    }

    @Schema(description = "선택 동의")
    public record OptionalTerms(
            @Schema(description = "(선택) 야간(21시 이후) 알림 수신 동의", example = "false")
            boolean nightNotification,

            @Schema(description = "(선택) 홍보 및 마케팅 이용 동의", example = "false")
            boolean marketing,

            @Schema(description = "(선택) 마케팅 목적 개인정보 제3자 제공 동의", example = "false")
            boolean marketingThirdParty
    ) {}
}
