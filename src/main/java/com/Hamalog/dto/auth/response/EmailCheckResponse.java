package com.Hamalog.dto.auth.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "이메일 가입 여부 확인 응답")
public record EmailCheckResponse(
        @Schema(description = "이미 가입된 이메일인지", example = "true")
        boolean exists
) {
    public static EmailCheckResponse from(boolean exists) {
        return new EmailCheckResponse(exists);
    }
}
