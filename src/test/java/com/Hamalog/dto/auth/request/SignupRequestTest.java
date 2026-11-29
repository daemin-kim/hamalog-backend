package com.Hamalog.dto.auth.request;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("SignupRequest DTO Tests")
class SignupRequestTest {

    private Validator validator;

    @BeforeEach
    void setUp() {
        ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @Test
    @DisplayName("Should create valid SignupRequest with valid data")
    void constructor_WithValidData_ShouldCreateValidRequest() {
        // given
        SignupRequest signupRequest = new SignupRequest(
                "user@example.com",
                "Password123!",
                "홍길동",
                "길동이",
                "01012345678",
                LocalDate.of(1990, 1, 1),
                TermsAgreementFixtures.requiredOnly()
        );

        // when
        Set<ConstraintViolation<SignupRequest>> violations = validator.validate(signupRequest);

        // then
        assertThat(violations).isEmpty();
        assertThat(signupRequest.loginId()).isEqualTo("user@example.com");
        assertThat(signupRequest.password()).isEqualTo("Password123!");
        assertThat(signupRequest.name()).isEqualTo("홍길동");
        assertThat(signupRequest.nickName()).isEqualTo("길동이");
        assertThat(signupRequest.phoneNumber()).isEqualTo("01012345678");
        assertThat(signupRequest.birth()).isEqualTo(LocalDate.of(1990, 1, 1));
    }

    // LoginId validation tests
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\t", "\n"})
    @DisplayName("Should fail validation when loginId is null, empty, or blank")
    void validation_WithInvalidLoginId_ShouldFailValidation(String invalidLoginId) {
        // given
        SignupRequest signupRequest = createValidSignupRequestBuilder()
                .loginId(invalidLoginId)
                .build();

        // when
        Set<ConstraintViolation<SignupRequest>> violations = validator.validate(signupRequest);

        // then
        assertThat(violations).hasSizeGreaterThanOrEqualTo(1);
        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("loginId"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"invalid-email", "user@", "@example.com", "user.example.com", "user@.com"})
    @DisplayName("Should fail validation when loginId is not valid email format")
    void validation_WithInvalidEmailFormat_ShouldFailValidation(String invalidEmail) {
        // given
        SignupRequest signupRequest = createValidSignupRequestBuilder()
                .loginId(invalidEmail)
                .build();

        // when
        Set<ConstraintViolation<SignupRequest>> violations = validator.validate(signupRequest);

        // then
        assertThat(violations).hasSizeGreaterThanOrEqualTo(1);
        assertThat(violations).anyMatch(v -> 
                v.getPropertyPath().toString().equals("loginId") && 
                v.getMessage().contains("email") || v.getMessage().contains("이메일")
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"user@gmail.com", "test.user@example.co.kr", "user123+tag@domain.org"})
    @DisplayName("Should pass validation with valid email formats")
    void validation_WithValidEmailFormats_ShouldPassValidation(String validEmail) {
        // given
        SignupRequest signupRequest = createValidSignupRequestBuilder()
                .loginId(validEmail)
                .build();

        // when
        Set<ConstraintViolation<SignupRequest>> violations = validator.validate(signupRequest);

        // then
        assertThat(violations).isEmpty();
    }

    // Password validation tests
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\t"})
    @DisplayName("Should fail validation when password is null, empty, or blank")
    void validation_WithInvalidPassword_ShouldFailValidation(String invalidPassword) {
        // given
        SignupRequest signupRequest = createValidSignupRequestBuilder()
                .password(invalidPassword)
                .build();

        // when
        Set<ConstraintViolation<SignupRequest>> violations = validator.validate(signupRequest);

        // then
        assertThat(violations).hasSizeGreaterThanOrEqualTo(1);
        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("password"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Abc12!",                 // 6자 (8자 미만)
            "Abcdefgh1234567890!@#",  // 21자 (20자 초과)
            "password123",            // 특수문자 없음 (기존 가입 규칙에선 통과하던 값)
            "password!!",             // 숫자 없음
            "12345678!",              // 영문 없음
            "Pass 1234!",             // 공백 포함
            "비밀번호1234!a"           // 한글 포함
    })
    @DisplayName("비밀번호 규칙(8~20자, 영문·숫자·특수문자)을 어기면 한국어 메시지 하나로 실패")
    void validation_WithPasswordBreakingRule_ShouldFail(String invalidPassword) {
        // given
        SignupRequest signupRequest = createValidSignupRequestBuilder()
                .password(invalidPassword)
                .build();

        // when
        Set<ConstraintViolation<SignupRequest>> violations = validator.validate(signupRequest);

        // then
        assertThat(violations)
                .filteredOn(v -> v.getPropertyPath().toString().equals("password"))
                .singleElement()
                .satisfies(v -> assertThat(v.getMessage())
                        .isEqualTo("비밀번호는 영문, 숫자, 특수문자를 섞어 8~20자로 입력해 주세요."));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Hamalog1!",              // 일반적인 값
            "abcd123_",               // 밑줄도 특수문자로 인정
            "a1-b2.c3~",              // 하이픈·마침표·물결
            "Abcdefgh123456789!@#",   // 정확히 20자
            "Abc1234!"                // 정확히 8자
    })
    @DisplayName("비밀번호 규칙을 지키면 통과")
    void validation_WithPasswordFollowingRule_ShouldPass(String validPassword) {
        // given
        SignupRequest signupRequest = createValidSignupRequestBuilder()
                .password(validPassword)
                .build();

        // when & then
        assertThat(validator.validate(signupRequest)).isEmpty();
    }

    // Name validation tests
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\t"})
    @DisplayName("Should fail validation when name is null, empty, or blank")
    void validation_WithInvalidName_ShouldFailValidation(String invalidName) {
        // given
        SignupRequest signupRequest = createValidSignupRequestBuilder()
                .name(invalidName)
                .build();

        // when
        Set<ConstraintViolation<SignupRequest>> violations = validator.validate(signupRequest);

        // then
        assertThat(violations).hasSizeGreaterThanOrEqualTo(1);
        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("name"));
    }

    @Test
    @DisplayName("Should fail validation when name is too long")
    void validation_WithTooLongName_ShouldFailValidation() {
        // given
        String longName = "a".repeat(16); // 16 characters
        SignupRequest signupRequest = createValidSignupRequestBuilder()
                .name(longName)
                .build();

        // when
        Set<ConstraintViolation<SignupRequest>> violations = validator.validate(signupRequest);

        // then
        assertThat(violations).hasSizeGreaterThanOrEqualTo(1);
        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("name"));
    }

    @Test
    @DisplayName("이름은 보이는 글자 수로 센다: 이모지·한글 섞인 15자는 통과, 16자는 이름 한도 메시지로 실패")
    void validation_NameCountsGraphemes() {
        String fifteen = "하마🦛".repeat(5); // 보이는 글자 15자 (UTF-16 20 단위)
        assertThat(fifteen.length()).isGreaterThan(15);
        assertThat(validator.validate(createValidSignupRequestBuilder().name(fifteen).build())).isEmpty();

        Set<ConstraintViolation<SignupRequest>> violations =
                validator.validate(createValidSignupRequestBuilder().name(fifteen + "하").build());
        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("name")
                && v.getMessage().equals("이름은 15자까지 입력할 수 있어요."));
    }

    // Nickname validation tests
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\t"})
    @DisplayName("Should fail validation when nickName is null, empty, or blank")
    void validation_WithInvalidNickName_ShouldFailValidation(String invalidNickName) {
        // given
        SignupRequest signupRequest = createValidSignupRequestBuilder()
                .nickName(invalidNickName)
                .build();

        // when
        Set<ConstraintViolation<SignupRequest>> violations = validator.validate(signupRequest);

        // then
        assertThat(violations).hasSizeGreaterThanOrEqualTo(1);
        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("nickName"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"nick@", "한글!", "하마 로그", "열한글자닉네임입니다요", "ㅎㅎ"})
    @DisplayName("닉네임에 특수문자·공백·자모가 있거나 10자를 넘으면 실패")
    void validation_WithInvalidNickNamePattern_ShouldFailValidation(String invalidNickName) {
        // given
        SignupRequest signupRequest = createValidSignupRequestBuilder()
                .nickName(invalidNickName)
                .build();

        // when
        Set<ConstraintViolation<SignupRequest>> violations = validator.validate(signupRequest);

        // then
        assertThat(violations).hasSizeGreaterThanOrEqualTo(1);
        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("nickName"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"홍길동", "GilDong", "길동", "John", "김", "a", "김영수김영수", "너무긴닉네임이다", "하마2", "nick123", "2026"})
    @DisplayName("닉네임은 한글·영문·숫자 1~10자면 통과 (숫자 허용)")
    void validation_WithValidNickNamePatterns_ShouldPassValidation(String validNickName) {
        // given
        SignupRequest signupRequest = createValidSignupRequestBuilder()
                .nickName(validNickName)
                .build();

        // when
        Set<ConstraintViolation<SignupRequest>> violations = validator.validate(signupRequest);

        // then
        assertThat(violations).isEmpty();
    }

    // Phone number validation tests
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\t"})
    @DisplayName("Should fail validation when phoneNumber is null, empty, or blank")
    void validation_WithInvalidPhoneNumber_ShouldFailValidation(String invalidPhoneNumber) {
        // given
        SignupRequest signupRequest = createValidSignupRequestBuilder()
                .phoneNumber(invalidPhoneNumber)
                .build();

        // when
        Set<ConstraintViolation<SignupRequest>> violations = validator.validate(signupRequest);

        // then
        assertThat(violations).hasSizeGreaterThanOrEqualTo(1);
        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("phoneNumber"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0101234567", "010123456789", "01112345678", "02012345678", "010-1234-5678", "010 1234 5678"})
    @DisplayName("Should fail validation with invalid phone number patterns")
    void validation_WithInvalidPhoneNumberPattern_ShouldFailValidation(String invalidPhoneNumber) {
        // given
        SignupRequest signupRequest = createValidSignupRequestBuilder()
                .phoneNumber(invalidPhoneNumber)
                .build();

        // when
        Set<ConstraintViolation<SignupRequest>> violations = validator.validate(signupRequest);

        // then
        assertThat(violations).hasSizeGreaterThanOrEqualTo(1);
        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("phoneNumber"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"01012345678", "01087654321", "01000000000", "01099999999"})
    @DisplayName("Should pass validation with valid phone number patterns")
    void validation_WithValidPhoneNumberPatterns_ShouldPassValidation(String validPhoneNumber) {
        // given
        SignupRequest signupRequest = createValidSignupRequestBuilder()
                .phoneNumber(validPhoneNumber)
                .build();

        // when
        Set<ConstraintViolation<SignupRequest>> violations = validator.validate(signupRequest);

        // then
        assertThat(violations).isEmpty();
    }

    // Birth date validation tests
    @Test
    @DisplayName("Should fail validation when birth is null")
    void validation_WithNullBirth_ShouldFailValidation() {
        // given
        SignupRequest signupRequest = new SignupRequest(
                "user@example.com", "Password123!", "홍길동", "길동이", "01012345678", null,
                TermsAgreementFixtures.requiredOnly()
        );

        // when
        Set<ConstraintViolation<SignupRequest>> violations = validator.validate(signupRequest);

        // then
        assertThat(violations).hasSizeGreaterThanOrEqualTo(1);
        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("birth"));
    }

    @Test
    @DisplayName("Should fail validation when birth is in the future")
    void validation_WithFutureBirth_ShouldFailValidation() {
        // given
        LocalDate futureDate = LocalDate.now().plusDays(1);
        SignupRequest signupRequest = createValidSignupRequestBuilder()
                .birth(futureDate)
                .build();

        // when
        Set<ConstraintViolation<SignupRequest>> violations = validator.validate(signupRequest);

        // then
        assertThat(violations).hasSizeGreaterThanOrEqualTo(1);
        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("birth"));
    }

    @Test
    @DisplayName("Should pass validation with past birth date")
    void validation_WithPastBirth_ShouldPassValidation() {
        // given
        LocalDate pastDate = LocalDate.now().minusYears(20);
        SignupRequest signupRequest = createValidSignupRequestBuilder()
                .birth(pastDate)
                .build();

        // when
        Set<ConstraintViolation<SignupRequest>> violations = validator.validate(signupRequest);

        // then
        assertThat(violations).isEmpty();
    }

    // 약관 동의 (G3)
    @Test
    @DisplayName("약관 동의(agreements)가 없으면 실패")
    void validation_WithoutAgreements_ShouldFail() {
        SignupRequest signupRequest = createValidSignupRequestBuilder().agreements(null).build();

        assertThat(validator.validate(signupRequest))
                .anyMatch(v -> v.getPropertyPath().toString().equals("agreements"));
    }

    @Test
    @DisplayName("필수 약관 중 하나라도 false 면 해당 항목 경로로 한국어 메시지와 함께 실패")
    void validation_WithRequiredTermFalse_ShouldFail() {
        TermsAgreementRequest agreements = new TermsAgreementRequest(
                new TermsAgreementRequest.RequiredTerms(true, false, false, true), null, "v2");
        SignupRequest signupRequest = createValidSignupRequestBuilder().agreements(agreements).build();

        Set<ConstraintViolation<SignupRequest>> violations = validator.validate(signupRequest);

        assertThat(violations).extracting(v -> v.getPropertyPath().toString())
                .containsExactlyInAnyOrder("agreements.required.termsOfService", "agreements.required.privacyPolicy");
        assertThat(violations).extracting(ConstraintViolation::getMessage)
                .contains("서비스 이용약관에 동의해 주세요.", "개인정보 수집·이용에 동의해 주세요.");
    }

    @Test
    @DisplayName("건강 정보(민감정보) 처리 동의는 별도 필수 항목 — false 면 실패")
    void validation_WithoutSensitiveInfoConsent_ShouldFail() {
        TermsAgreementRequest agreements = new TermsAgreementRequest(
                new TermsAgreementRequest.RequiredTerms(true, true, true, false), null, "v2");

        Set<ConstraintViolation<SignupRequest>> violations =
                validator.validate(createValidSignupRequestBuilder().agreements(agreements).build());

        assertThat(violations).extracting(v -> v.getPropertyPath().toString())
                .containsExactly("agreements.required.sensitiveInfo");
        assertThat(violations).extracting(ConstraintViolation::getMessage)
                .containsExactly("건강 정보 처리에 동의해 주세요.");
    }

    @Test
    @DisplayName("선택 동의는 생략하거나 false 여도 통과")
    void validation_WithoutOptionalTerms_ShouldPass() {
        TermsAgreementRequest agreements = new TermsAgreementRequest(
                new TermsAgreementRequest.RequiredTerms(true, true, true, true), null, "v2");

        assertThat(validator.validate(createValidSignupRequestBuilder().agreements(agreements).build())).isEmpty();
    }

    // Record functionality tests
    @Test
    @DisplayName("Should maintain record equality and hashCode behavior")
    void record_ShouldMaintainEqualityAndHashCode() {
        // given
        SignupRequest request1 = createValidSignupRequestBuilder().build();
        SignupRequest request2 = createValidSignupRequestBuilder().build();
        SignupRequest request3 = createValidSignupRequestBuilder()
                .loginId("different@example.com")
                .build();

        // then
        assertThat(request1).isEqualTo(request2);
        assertThat(request1).isNotEqualTo(request3);
        assertThat(request1.hashCode()).isEqualTo(request2.hashCode());
    }

    @Test
    @DisplayName("Should have proper toString representation")
    void toString_ShouldContainFieldInformation() {
        // given
        SignupRequest signupRequest = createValidSignupRequestBuilder().build();

        // when
        String result = signupRequest.toString();

        // then
        assertThat(result).contains("SignupRequest");
        assertThat(result).contains("user@example.com");
        assertThat(result).contains("홍길동");
        assertThat(result).contains("길동이");
    }

    @Test
    @DisplayName("Should handle multiple validation errors")
    void validation_WithMultipleErrors_ShouldReturnAllViolations() {
        // given - all fields are invalid
        SignupRequest invalidRequest = new SignupRequest(
                "invalid-email", "123", "", "invalid123!", "123456789", LocalDate.now().plusDays(1), null
        );

        // when
        Set<ConstraintViolation<SignupRequest>> violations = validator.validate(invalidRequest);

        // then
        assertThat(violations).hasSizeGreaterThanOrEqualTo(6); // Should have violations for all fields
    }

    // Helper method to create valid SignupRequest builder
    private SignupRequestBuilder createValidSignupRequestBuilder() {
        return new SignupRequestBuilder()
                .loginId("user@example.com")
                .password("Password123!")
                .name("홍길동")
                .nickName("길동이")
                .phoneNumber("01012345678")
                .birth(LocalDate.of(1990, 1, 1));
    }

    // Helper builder class for test data creation
    private static class SignupRequestBuilder {
        private String loginId;
        private String password;
        private String name;
        private String nickName;
        private String phoneNumber;
        private LocalDate birth;
        private TermsAgreementRequest agreements = TermsAgreementFixtures.requiredOnly();

        public SignupRequestBuilder agreements(TermsAgreementRequest agreements) {
            this.agreements = agreements;
            return this;
        }

        public SignupRequestBuilder loginId(String loginId) {
            this.loginId = loginId;
            return this;
        }

        public SignupRequestBuilder password(String password) {
            this.password = password;
            return this;
        }

        public SignupRequestBuilder name(String name) {
            this.name = name;
            return this;
        }

        public SignupRequestBuilder nickName(String nickName) {
            this.nickName = nickName;
            return this;
        }

        public SignupRequestBuilder phoneNumber(String phoneNumber) {
            this.phoneNumber = phoneNumber;
            return this;
        }

        public SignupRequestBuilder birth(LocalDate birth) {
            this.birth = birth;
            return this;
        }

        public SignupRequest build() {
            return new SignupRequest(loginId, password, name, nickName, phoneNumber, birth, agreements);
        }
    }
}