package com.Hamalog.dto.auth.request;

import com.Hamalog.validation.ValidPassword;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "비밀번호 변경 요청")
public record PasswordChangeRequest(
        @NotBlank(message = "{password.current.notBlank}")
        @Schema(description = "현재 비밀번호", example = "currentPassword123!", requiredMode = Schema.RequiredMode.REQUIRED)
        String currentPassword,

        @NotBlank(message = "{password.new.notBlank}")
        @ValidPassword
        @Schema(description = "새 비밀번호 (영문·숫자·특수문자 각 1자 이상, 8~20자 — 회원가입과 같은 규칙)", example = "newPassword123!", requiredMode = Schema.RequiredMode.REQUIRED)
        String newPassword,

        @NotBlank(message = "{password.confirm.notBlank}")
        @Schema(description = "새 비밀번호 확인", example = "newPassword123!", requiredMode = Schema.RequiredMode.REQUIRED)
        String confirmPassword
) {
    /**
     * 새 비밀번호와 확인 비밀번호가 일치하는지 확인
     */
    public boolean isPasswordConfirmed() {
        return newPassword != null && newPassword.equals(confirmPassword);
    }
}
