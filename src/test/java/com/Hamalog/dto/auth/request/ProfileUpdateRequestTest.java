package com.Hamalog.dto.auth.request;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("프로필 수정 요청 검증")
class ProfileUpdateRequestTest {

    private Validator validator;

    @BeforeEach
    void setUp() {
        validator = Validation.buildDefaultValidatorFactory().getValidator();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "01012345678"})
    @DisplayName("휴대폰 번호: 빈 문자열(지우기)과 010 형식은 통과")
    void validPhoneNumber(String phoneNumber) {
        assertThat(validator.validate(new ProfileUpdateRequest(null, null, phoneNumber, null))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {" ", "0101234567", "02-123-4567", "011123456789"})
    @DisplayName("휴대폰 번호: 그 밖의 값은 형식 오류")
    void invalidPhoneNumber(String phoneNumber) {
        assertThat(validator.validate(new ProfileUpdateRequest(null, null, phoneNumber, null))).hasSize(1);
    }
}
