package com.Hamalog.dto.auth.request;

import com.Hamalog.security.LoginIds;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 이메일 가입 여부 확인 요청. loginId 규칙은 {@link LoginRequest} 와 같다 (공백 제거·소문자 후 ASCII 이메일).
 */
@Schema(description = "이메일 가입 여부 확인 요청")
public record EmailCheckRequest(
        @Schema(description = "확인할 로그인 ID (영문 이메일, 대소문자 무시, 한글 도메인은 punycode)", example = "user@example.com",
                requiredMode = Schema.RequiredMode.REQUIRED, maxLength = LoginIds.MAX_LENGTH)
        @NotBlank(message = "{auth.loginId.notBlank}")
        @Email(message = "{member.loginId.email}")
        @Size(max = LoginIds.MAX_LENGTH, message = "{auth.loginId.size}")
        @Pattern(regexp = LoginIds.PATTERN, message = "{auth.loginId.format}")
        String loginId
) {

    public EmailCheckRequest {
        loginId = LoginIds.normalize(loginId);
    }
}
