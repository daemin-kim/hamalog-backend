package com.Hamalog.dto.auth.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "Google 로그인 요청 (클라이언트가 Google 에서 받은 ID 토큰)")
public record GoogleTokenLoginRequest(
        @Schema(description = "Google ID 토큰 (JWT). 웹은 Google Identity Services 응답의 credential",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "{google.idToken.notBlank}")
        @Size(max = 4096, message = "{google.idToken.size}")
        String idToken
) {
    /** 토큰이 로그에 찍히지 않도록 가린다 */
    @Override
    public String toString() {
        return "GoogleTokenLoginRequest[idToken=" + (idToken == null ? "null" : "***") + "]";
    }
}
