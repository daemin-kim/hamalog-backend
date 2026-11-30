package com.Hamalog.dto.auth.request;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("LoginRequest DTO Tests")
class LoginRequestTest {

    private Validator validator;

    @BeforeEach
    void setUp() {
        ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @Test
    @DisplayName("Should create valid LoginRequest with valid data")
    void constructor_WithValidData_ShouldCreateValidRequest() {
        // given
        String loginId = "user@example.com";
        String password = "validpassword";

        // when
        LoginRequest loginRequest = new LoginRequest(loginId, password);

        // then
        assertThat(loginRequest.loginId()).isEqualTo(loginId);
        assertThat(loginRequest.password()).isEqualTo(password);

        Set<ConstraintViolation<LoginRequest>> violations = validator.validate(loginRequest);
        assertThat(violations).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\t", "\n"})
    @DisplayName("Should fail validation when loginId is null, empty, or blank")
    void validation_WithInvalidLoginId_ShouldFailValidation(String invalidLoginId) {
        // given
        LoginRequest loginRequest = new LoginRequest(invalidLoginId, "validpassword");

        // when
        Set<ConstraintViolation<LoginRequest>> violations = validator.validate(loginRequest);

        // then (공백만이면 정규화 뒤 빈 문자열 → 필수·형식 위반이 함께 나올 수 있다)
        assertThat(violations).isNotEmpty();
        assertThat(violations).extracting(v -> v.getPropertyPath().toString()).containsOnly("loginId");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\t", "\n"})
    @DisplayName("Should fail validation when password is null, empty, or blank")
    void validation_WithInvalidPassword_ShouldFailValidation(String invalidPassword) {
        // given
        LoginRequest loginRequest = new LoginRequest("user@example.com", invalidPassword);

        // when
        Set<ConstraintViolation<LoginRequest>> violations = validator.validate(loginRequest);

        // then
        assertThat(violations).hasSizeGreaterThanOrEqualTo(1);
        assertThat(violations).anyMatch(v -> 
                v.getPropertyPath().toString().equals("password")
        );
    }

    @Test
    @DisplayName("Should fail validation when loginId exceeds maximum length")
    void validation_WithTooLongLoginId_ShouldFailValidation() {
        // given
        String tooLongLoginId = "a".repeat(89) + "@example.com"; // 101 characters
        LoginRequest loginRequest = new LoginRequest(tooLongLoginId, "validpassword");

        // when
        Set<ConstraintViolation<LoginRequest>> violations = validator.validate(loginRequest);

        // then
        assertThat(violations).hasSize(1);
        assertThat(violations.iterator().next().getPropertyPath().toString()).isEqualTo("loginId");
    }

    @Test
    @DisplayName("Should fail validation when password is too short")
    void validation_WithTooShortPassword_ShouldFailValidation() {
        // given
        String tooShortPassword = "12345"; // 5 characters
        LoginRequest loginRequest = new LoginRequest("user@example.com", tooShortPassword);

        // when
        Set<ConstraintViolation<LoginRequest>> violations = validator.validate(loginRequest);

        // then
        assertThat(violations).hasSize(1);
        assertThat(violations.iterator().next().getPropertyPath().toString()).isEqualTo("password");
    }

    @Test
    @DisplayName("Should fail validation when password is too long")
    void validation_WithTooLongPassword_ShouldFailValidation() {
        // given
        String tooLongPassword = "a".repeat(101); // 101 characters
        LoginRequest loginRequest = new LoginRequest("user@example.com", tooLongPassword);

        // when
        Set<ConstraintViolation<LoginRequest>> violations = validator.validate(loginRequest);

        // then
        assertThat(violations).hasSize(1);
        assertThat(violations.iterator().next().getPropertyPath().toString()).isEqualTo("password");
    }

    @Test
    @DisplayName("Should pass validation with boundary values")
    void validation_WithBoundaryValues_ShouldPassValidation() {
        // given - minimum valid password length (6 characters)
        LoginRequest minPasswordRequest = new LoginRequest("user@example.com", "123456");
        
        // given - maximum valid loginId length (100 characters)
        String maxLoginId = "a".repeat(88) + "@example.com";
        LoginRequest maxLoginIdRequest = new LoginRequest(maxLoginId, "validpassword");
        
        // given - maximum valid password length (100 characters)
        String maxPassword = "a".repeat(100);
        LoginRequest maxPasswordRequest = new LoginRequest("user@example.com", maxPassword);

        // when & then
        assertThat(validator.validate(minPasswordRequest)).isEmpty();
        assertThat(validator.validate(maxLoginIdRequest)).isEmpty();
        assertThat(validator.validate(maxPasswordRequest)).isEmpty();
    }

    @Test
    @DisplayName("Should handle multiple validation errors")
    void validation_WithMultipleErrors_ShouldReturnAllViolations() {
        // given
        LoginRequest invalidRequest = new LoginRequest("", "123"); // both invalid

        // when
        Set<ConstraintViolation<LoginRequest>> violations = validator.validate(invalidRequest);

        // then (빈 loginId 는 필수·형식 위반 둘 다)
        assertThat(violations).extracting(ConstraintViolation::getPropertyPath)
                .extracting(Object::toString)
                .containsOnly("loginId", "password")
                .contains("loginId", "password");
    }

    @Test
    @DisplayName("Should maintain record equality and hashCode behavior")
    void record_ShouldMaintainEqualityAndHashCode() {
        // given
        LoginRequest request1 = new LoginRequest("user@example.com", "password123");
        LoginRequest request2 = new LoginRequest("user@example.com", "password123");
        LoginRequest request3 = new LoginRequest("other@example.com", "password123");

        // then
        assertThat(request1).isEqualTo(request2);
        assertThat(request1).isNotEqualTo(request3);
        assertThat(request1.hashCode()).isEqualTo(request2.hashCode());
        assertThat(request1.hashCode()).isNotEqualTo(request3.hashCode());
    }

    @Test
    @DisplayName("Should have proper toString representation")
    void toString_ShouldContainFieldInformation() {
        // given
        LoginRequest loginRequest = new LoginRequest("user@example.com", "password123");

        // when
        String result = loginRequest.toString();

        // then
        assertThat(result).contains("LoginRequest");
        assertThat(result).contains("loginId=user@example.com");
        assertThat(result).contains("password=password123");
    }

    @Test
    @DisplayName("Should handle special characters in loginId and password")
    void validation_WithSpecialCharacters_ShouldPassValidation() {
        // given
        LoginRequest loginRequest = new LoginRequest("user+test@example-domain.com", "p@ssw0rd!#$");

        // when
        Set<ConstraintViolation<LoginRequest>> violations = validator.validate(loginRequest);

        // then
        assertThat(violations).isEmpty();
        assertThat(loginRequest.loginId()).isEqualTo("user+test@example-domain.com");
        assertThat(loginRequest.password()).isEqualTo("p@ssw0rd!#$");
    }

    @Test
    @DisplayName("ASCII 가 아닌 로그인 ID(한글 로컬 부분·한글 도메인)는 형식 위반 — 한글 도메인은 punycode 로 (비밀번호는 그대로 받는다)")
    void validation_WithUnicodeCharacters_ShouldHandleCorrectly() {
        // given
        LoginRequest unicode = new LoginRequest("사용자@예시.com", "한글비밀번호123");
        LoginRequest punycode = new LoginRequest("user@xn--9n2bp8q.com", "한글비밀번호123");

        // then
        assertThat(validator.validate(unicode)).extracting(v -> v.getPropertyPath().toString())
                .containsExactly("loginId");
        assertThat(validator.validate(punycode)).isEmpty();
        assertThat(punycode.password()).isEqualTo("한글비밀번호123");
    }

    @Test
    @DisplayName("로그인 ID 는 앞뒤 공백을 지우고 소문자로 바꿔 보관한다")
    void loginIdIsNormalized() {
        LoginRequest request = new LoginRequest("  User+Test@Example-Domain.COM ", "password123");

        assertThat(request.loginId()).isEqualTo("user+test@example-domain.com");
        assertThat(validator.validate(request)).isEmpty();
    }
}
