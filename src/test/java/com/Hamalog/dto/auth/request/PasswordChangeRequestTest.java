package com.Hamalog.dto.auth.request;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("비밀번호 변경 요청 검증 테스트")
class PasswordChangeRequestTest {

    private Validator validator;

    @BeforeEach
    void setUp() {
        validator = Validation.buildDefaultValidatorFactory().getValidator();
    }

    @ParameterizedTest
    @ValueSource(strings = {"short1!", "noSpecial123", "abcd_123", "a1-b2.c3~"})
    @DisplayName("새 비밀번호는 회원가입과 같은 규칙으로 검증한다")
    void newPassword_usesSameRuleAsSignup(String newPassword) {
        // given
        PasswordChangeRequest changeRequest = new PasswordChangeRequest("Current123!", newPassword, newPassword);
        SignupRequest signupRequest = new SignupRequest(
                "user@example.com", newPassword, "홍길동", "길동이", "01012345678", java.time.LocalDate.of(1990, 1, 1),
                TermsAgreementFixtures.requiredOnly());

        // when
        boolean changeValid = validator.validate(changeRequest).isEmpty();
        boolean signupPasswordValid = validator.validate(signupRequest).stream()
                .noneMatch(v -> v.getPropertyPath().toString().equals("password"));

        // then
        assertThat(changeValid).isEqualTo(signupPasswordValid);
    }

    @Test
    @DisplayName("규칙 위반 시 한국어 메시지 하나만 낸다")
    void ruleViolation_singleKoreanMessage() {
        // given
        PasswordChangeRequest request = new PasswordChangeRequest("Current123!", "password123", "password123");

        // when
        Set<ConstraintViolation<PasswordChangeRequest>> violations = validator.validate(request);

        // then
        assertThat(violations).singleElement().satisfies(v -> {
            assertThat(v.getPropertyPath().toString()).isEqualTo("newPassword");
            assertThat(v.getMessage()).isEqualTo("비밀번호는 영문, 숫자, 특수문자를 섞어 8~20자로 입력해 주세요.");
        });
    }

    @Test
    @DisplayName("규칙을 지키면 통과")
    void validPassword_passes() {
        PasswordChangeRequest request = new PasswordChangeRequest("Current123!", "NewPass123!", "NewPass123!");

        assertThat(validator.validate(request)).isEmpty();
    }
}
