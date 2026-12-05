package com.Hamalog.dto.auth.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "로그인 응답 데이터")
public record LoginResponse(
        @JsonProperty("access_token")
        @Schema(description = "JWT 액세스 토큰", example = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiJ0ZXN0dXNlciIsImV4cCI6MTY5ODM2MDAwMH0.signature")
        String token,

        @JsonProperty("refresh_token")
        @Schema(description = "리프레시 토큰. 웹 앱(X-Client: hamalog-app/… (Web))이면 null — HttpOnly 쿠키 hamalog_refresh 로 준다",
                example = "abcdef1234567890...", nullable = true)
        String refreshToken,

        @JsonProperty("expires_in")
        @Schema(description = "액세스 토큰 만료 시간 (초)", example = "1800")
        long expiresIn,

        @JsonProperty("token_type")
        @Schema(description = "토큰 타입", example = "Bearer")
        String tokenType,

        @JsonProperty("member_id")
        @Schema(description = "회원 ID", example = "1")
        Long memberId,

        @JsonProperty("terms_consent_required")
        @Schema(description = "약관 동의가 필요한지 (동의한 적 없거나 약관 개정). true 면 앱이 홈 대신 약관 화면을 띄운다",
                example = "false")
        boolean termsConsentRequired,

        @JsonProperty("email_account_exists")
        @Schema(description = "Google 로그인 전용: 약관 동의가 필요한 로그인(terms_consent_required=true)이고, Google 이 확인한 이메일로 "
                + "가입한 이메일 계정이 따로 있으면 true. 앱은 약관 화면에 '이 이메일로 가입한 계정이 따로 있어요' 안내를 띄운다. "
                + "그 밖의 로그인은 늘 false", example = "false")
        boolean emailAccountExists
) {
    public LoginResponse(String token, String refreshToken, long expiresIn, String tokenType, Long memberId,
            boolean termsConsentRequired) {
        this(token, refreshToken, expiresIn, tokenType, memberId, termsConsentRequired, false);
    }

    public LoginResponse(String token, String refreshToken, long expiresIn, Long memberId, boolean termsConsentRequired) {
        this(token, refreshToken, expiresIn, "Bearer", memberId, termsConsentRequired);
    }

    // 아래 생성자는 약관 동의 여부를 모르는 하위 호환·테스트용 (termsConsentRequired=false)
    public LoginResponse(String token, String refreshToken, long expiresIn, Long memberId) {
        this(token, refreshToken, expiresIn, "Bearer", memberId, false);
    }

    public LoginResponse(String token, String refreshToken, long expiresIn) {
        this(token, refreshToken, expiresIn, "Bearer", null, false);
    }

    public LoginResponse(String token) {
        this(token, null, 3600, "Bearer", null, false);
    }

    /** 웹 앱 응답: refresh token 은 쿠키로만 주고 본문은 null (키는 남긴다) */
    public LoginResponse withoutRefreshToken() {
        return new LoginResponse(token, null, expiresIn, tokenType, memberId, termsConsentRequired, emailAccountExists);
    }

    /** Google 첫 로그인: 같은 이메일의 이메일 가입 계정이 따로 있다고 알린다 */
    public LoginResponse withEmailAccountExists() {
        return new LoginResponse(token, refreshToken, expiresIn, tokenType, memberId, termsConsentRequired, true);
    }
}
