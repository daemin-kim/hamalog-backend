package com.Hamalog.dto.auth.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "이메일 가입 여부 확인 요청")
public record EmailCheckRequest(
        @Schema(description = "확인할 로그인 ID (이메일)", example = "user@example.com",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "{auth.loginId.notBlank}")
        @Email(message = "{member.loginId.email}")
        @Size(max = 100, message = "{auth.loginId.size}")
        String loginId
) {}
