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
        @Schema(description = "필수 약관. 가입 때는 4개 모두 true, 재동의 때는 missingConsents 항목만 true 로 보내면 된다 (나머지는 생략 가능, 보내도 기존 동의 시각을 유지). 필요한 항목을 빠뜨리거나 false 면 400 INVALID_INPUT + violations", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "{terms.required.notNull}")
        @Valid
        RequiredTerms required,

        @Schema(description = "선택 동의 3개. 생략하면 회원가입은 모두 미동의, 재동의는 기존 선택 동의 유지")
        @Valid
        OptionalTerms optional,

        @Schema(description = "동의한 약관 버전 (서버 hamalog.terms.version 과 같아야 한다)", example = "v2",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "{terms.version.notBlank}")
        @Size(max = 20, message = "{terms.version.size}")
        String version
) {

    @Schema(description = "필수 약관 동의")
    public record RequiredTerms(
            @Schema(description = "(필수) 만 14세 이상입니다", example = "true")
            @AssertTrue(message = "{terms.ageOver14.assertTrue}")
            Boolean ageOver14,

            @Schema(description = "(필수) 서비스 이용약관 동의", example = "true")
            @AssertTrue(message = "{terms.termsOfService.assertTrue}")
            Boolean termsOfService,

            @Schema(description = "(필수) 개인정보 수집·이용 동의", example = "true")
            @AssertTrue(message = "{terms.privacyPolicy.assertTrue}")
            Boolean privacyPolicy,

            @Schema(description = "(필수) 건강 정보(민감정보) 처리 동의 — 개인정보보호법 제23조, 일반 수집·이용 동의와 별도",
                    example = "true")
            @AssertTrue(message = "{terms.sensitiveInfo.assertTrue}")
            Boolean sensitiveInfo
    ) {
        /**
         * 항목을 빠뜨리거나 false 로 보냈을 때의 안내 (@AssertTrue 메시지와 같음, ValidationMessages.properties)
         */
        public static String messageOf(String item) {
            return java.util.ResourceBundle.getBundle("ValidationMessages", java.util.Locale.KOREAN)
                    .getString("terms." + item + ".assertTrue");
        }

        /**
         * 항목 이름(TermsRevisions 와 같음)으로 동의 여부. 보내지 않은 항목은 null.
         */
        public Boolean valueOf(String item) {
            return switch (item) {
                case "ageOver14" -> ageOver14;
                case "termsOfService" -> termsOfService;
                case "privacyPolicy" -> privacyPolicy;
                case "sensitiveInfo" -> sensitiveInfo;
                default -> throw new IllegalArgumentException("알 수 없는 필수 약관 항목: " + item);
            };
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
