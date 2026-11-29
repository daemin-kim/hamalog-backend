package com.Hamalog.dto.auth.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "Apple로 로그인 요청 (iOS 네이티브 Sign in with Apple 결과)")
public record AppleTokenLoginRequest(
        @Schema(description = "credential.identityToken (JWT)", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "{apple.identityToken.notBlank}")
        @Size(max = 4096, message = "{apple.identityToken.size}")
        String identityToken,

        @Schema(description = "credential.authorizationCode (선택). 탈퇴 시 Apple 토큰 폐기에 쓸 refresh token 교환용")
        @Size(max = 1024, message = "{apple.authorizationCode.size}")
        String authorizationCode,

        @Schema(description = "credential.fullName (선택, Apple 이 첫 인증 때만 준다). 이후 요청에선 무시된다")
        @Valid
        FullName fullName,

        @Schema(description = "앱이 만든 원문 nonce (필수). Apple 인증 요청(ASAuthorizationAppleIDRequest.nonce)에는 "
                + "이 값의 SHA-256 hex 를 넣는다. 서버는 identity token 의 nonce 클레임이 SHA-256(이 값)인지 확인한다",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "{apple.nonce.notBlank}")
        @Size(max = 256, message = "{apple.nonce.size}")
        String nonce
) {

    @Schema(description = "Apple 이 준 이름")
    public record FullName(
            @Schema(description = "이름 (givenName)", example = "하마")
            @Size(max = 50, message = "{apple.fullName.size}")
            String givenName,

            @Schema(description = "성 (familyName)", example = "김")
            @Size(max = 50, message = "{apple.fullName.size}")
            String familyName
    ) {
        private static final java.util.regex.Pattern HANGUL = java.util.regex.Pattern.compile("^[가-힣]+$");

        /**
         * 표시용 이름. 둘 다 한글이면 "성이름"(김하마), 아니면 "이름 성"(John Appleseed), 하나만 있으면 그 값.
         */
        public String toDisplayName() {
            String given = givenName == null ? "" : givenName.strip();
            String family = familyName == null ? "" : familyName.strip();
            if (given.isEmpty() || family.isEmpty()) {
                return given.isEmpty() ? (family.isEmpty() ? null : family) : given;
            }
            if (HANGUL.matcher(given).matches() && HANGUL.matcher(family).matches()) {
                return family + given;
            }
            return given + " " + family;
        }
    }

    /** 토큰이 로그에 찍히지 않도록 가린다 */
    @Override
    public String toString() {
        return "AppleTokenLoginRequest[identityToken=***, authorizationCode=" + (authorizationCode == null ? "null" : "***")
                + ", fullName=" + (fullName == null ? "null" : "***") + ", nonce=" + (nonce == null ? "null" : "***") + "]";
    }
}
