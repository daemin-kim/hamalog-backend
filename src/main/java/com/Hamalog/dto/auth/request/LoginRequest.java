package com.Hamalog.dto.auth.request;

import com.Hamalog.security.LoginIds;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 로그인 요청. loginId 는 앞뒤 공백을 지우고 소문자로 바꾼 뒤 ASCII 이메일 형식({@link LoginIds#PATTERN})만 받는다.
 */
@Schema(description = "로그인 요청 데이터")
public record LoginRequest(
        @Schema(description = "사용자 로그인 ID (영문 이메일, 대소문자 무시, 한글 도메인은 punycode)", example = "user@example.com",
                requiredMode = Schema.RequiredMode.REQUIRED, maxLength = LoginIds.MAX_LENGTH)
        @NotBlank(message = "{auth.loginId.notBlank}")
        @Size(max = LoginIds.MAX_LENGTH, message = "{auth.loginId.size}")
        @Pattern(regexp = LoginIds.PATTERN, message = "{auth.loginId.format}")
        String loginId,
        
        @Schema(description = "사용자 비밀번호", example = "********", requiredMode = Schema.RequiredMode.REQUIRED, format = "password")
        @NotBlank(message = "{auth.password.notBlank}")
        @Size(min = 6, max = 100, message = "{auth.password.size}")
        String password
) {

    public LoginRequest {
        loginId = LoginIds.normalize(loginId);
    }
}
