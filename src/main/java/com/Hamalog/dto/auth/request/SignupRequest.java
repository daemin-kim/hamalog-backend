package com.Hamalog.dto.auth.request;

import com.Hamalog.security.LoginIds;
import com.Hamalog.validation.MaxGraphemes;
import com.Hamalog.validation.ValidNickname;
import com.Hamalog.validation.ValidPassword;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;

/**
 * 회원가입 요청. loginId 는 앞뒤 공백을 지우고 소문자로 바꿔 저장한다 (ASCII 이메일만, {@link LoginIds#PATTERN}).
 */
@Schema(description = "회원가입 요청 데이터")
public record SignupRequest(
        @Schema(description = "로그인 ID (영문 이메일, 100자 이하, 소문자로 저장, 한글 도메인은 punycode)", example = "user@example.com",
                requiredMode = Schema.RequiredMode.REQUIRED, maxLength = LoginIds.MAX_LENGTH)
        @NotBlank @Email(message = "{member.loginId.email}")
        @Size(max = LoginIds.MAX_LENGTH, message = "{auth.loginId.size}")
        @Pattern(regexp = LoginIds.PATTERN, message = "{auth.loginId.format}")
        String loginId,
        
        @Schema(description = "비밀번호 (영문·숫자·특수문자 각 1자 이상, 8~20자)", example = "Hamalog123!", requiredMode = Schema.RequiredMode.REQUIRED, format = "password")
        @NotBlank @ValidPassword String password,
        
        @Schema(description = "사용자 이름 (1~15자)", example = "홍길동", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @MaxGraphemes(value = 15, message = "{member.name.size}") String name,
        
        @Schema(description = "닉네임 (한글·영문·숫자 1~10자)", example = "하마2", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @ValidNickname @MaxGraphemes(value = 10, message = "{member.nickname.size}") String nickName,
        
        @Schema(description = "전화번호 (010으로 시작하는 11자리 숫자)", example = "01012345678", requiredMode = Schema.RequiredMode.REQUIRED, pattern = "^010\\d{8}$")
        @NotBlank @Pattern(regexp = "^010\\d{8}$", message = "{member.phoneNumber.pattern}") String phoneNumber,
        
        @Schema(description = "생년월일", example = "1990-01-01", requiredMode = Schema.RequiredMode.REQUIRED, type = "string", format = "date")
        @NotNull 
        @Past(message = "{member.birth.past}")
        LocalDate birth,

        @Schema(description = "약관 동의 (필수 3개는 모두 true)", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "{terms.agreements.notNull}")
        @Valid
        TermsAgreementRequest agreements
) {

    public SignupRequest {
        loginId = LoginIds.normalize(loginId);
    }
}
