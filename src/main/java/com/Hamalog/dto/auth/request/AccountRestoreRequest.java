package com.Hamalog.dto.auth.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "탈퇴 취소(계정 복구) 요청")
public record AccountRestoreRequest(
        @Schema(description = "로그인 응답 403 ACCOUNT_DELETION_SCHEDULED 의 details.restoreToken (5분, 1회용)",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "{auth.restoreToken.notBlank}")
        @Size(max = 200, message = "{auth.restoreToken.size}")
        String restoreToken
) {

    /** 토큰이 로그에 찍히지 않도록 가린다 */
    @Override
    public String toString() {
        return "AccountRestoreRequest[restoreToken=***]";
    }
}
