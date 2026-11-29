package com.Hamalog.dto.auth.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "카카오 앱 로그인 요청 (네이티브 카카오 SDK 로 받은 토큰)")
public record KakaoTokenLoginRequest(
        @Schema(description = "카카오 SDK 로그인 결과의 accessToken", example = "kakao-sdk-access-token",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "{kakao.accessToken.notBlank}")
        @Size(max = 2048, message = "{kakao.accessToken.size}")
        String kakaoAccessToken
) {
    /** 토큰이 로그에 찍히지 않도록 가린다 */
    @Override
    public String toString() {
        return "KakaoTokenLoginRequest[kakaoAccessToken=***]";
    }
}
