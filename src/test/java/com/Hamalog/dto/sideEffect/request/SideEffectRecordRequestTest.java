package com.Hamalog.dto.sideEffect.request;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

@DisplayName("증상 기록 생성 요청 DTO 테스트")
class SideEffectRecordRequestTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    @BeforeAll
    static void setUpValidator() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        validatorFactory.close();
    }

    private static SideEffectRecordRequest requestOf(SideEffectRecordRequest.SideEffectItem... items) {
        return new SideEffectRecordRequest(null, List.of(items));
    }

    @Nested
    @DisplayName("검증 성공")
    class Valid {

        @Test
        @DisplayName("성공: 증상 여러 개, 심각도 1-3")
        void success_withValidItems() {
            // given
            SideEffectRecordRequest request = requestOf(
                    new SideEffectRecordRequest.SideEffectItem(1L, 1),
                    new SideEffectRecordRequest.SideEffectItem(2L, 2),
                    new SideEffectRecordRequest.SideEffectItem(3L, 3));

            // when
            Set<ConstraintViolation<SideEffectRecordRequest>> violations = validator.validate(request);

            // then
            assertThat(violations).isEmpty();
            assertThat(request.linkedMedicationScheduleId()).isNull();
            assertThat(request.sideEffects()).hasSize(3);
        }

        @Test
        @DisplayName("성공: 예전 클라이언트가 보내는 memberId·createdAt 은 무시된다")
        void success_ignoresLegacyFields() throws Exception {
            // given
            ObjectMapper objectMapper = JsonMapper.builder()
                    .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .build();
            String json = """
                    {"memberId": 99, "createdAt": "2025-01-01T00:00:00",
                     "sideEffects": [{"sideEffectId": 1, "degree": 2}]}
                    """;

            // when
            SideEffectRecordRequest request = objectMapper.readValue(json, SideEffectRecordRequest.class);

            // then
            assertThat(validator.validate(request)).isEmpty();
            assertThat(request.sideEffects()).containsExactly(new SideEffectRecordRequest.SideEffectItem(1L, 2));
        }
    }

    @Nested
    @DisplayName("검증 실패")
    class Invalid {

        @ParameterizedTest(name = "degree={0}")
        @ValueSource(ints = {0, 4, 5, -1})
        @DisplayName("실패: 심각도는 1(약함)~3(심각함)만 허용")
        void fail_degreeOutOfRange(int degree) {
            // given
            SideEffectRecordRequest request = requestOf(new SideEffectRecordRequest.SideEffectItem(1L, degree));

            // when
            Set<ConstraintViolation<SideEffectRecordRequest>> violations = validator.validate(request);

            // then
            assertThat(violations).extracting(v -> v.getPropertyPath().toString())
                    .containsExactly("sideEffects[0].degree");
        }

        @Test
        @DisplayName("실패: 증상 ID·심각도 누락")
        void fail_missingFields() {
            // given
            SideEffectRecordRequest request = requestOf(new SideEffectRecordRequest.SideEffectItem(null, null));

            // when
            Set<ConstraintViolation<SideEffectRecordRequest>> violations = validator.validate(request);

            // then
            assertThat(violations).extracting(v -> v.getPropertyPath().toString())
                    .containsExactlyInAnyOrder("sideEffects[0].sideEffectId", "sideEffects[0].degree");
        }

        @Test
        @DisplayName("실패: 빈 목록")
        void fail_emptyList() {
            // given
            SideEffectRecordRequest request = new SideEffectRecordRequest(null, List.of());

            // when & then
            assertThat(validator.validate(request)).extracting(v -> v.getPropertyPath().toString())
                    .containsExactly("sideEffects");
        }

        @Test
        @DisplayName("실패: 50개 초과")
        void fail_tooManyItems() {
            // given
            List<SideEffectRecordRequest.SideEffectItem> items = new ArrayList<>();
            IntStream.rangeClosed(1, 51).forEach(i -> items.add(new SideEffectRecordRequest.SideEffectItem((long) i, 1)));
            SideEffectRecordRequest request = new SideEffectRecordRequest(null, items);

            // when & then
            assertThat(validator.validate(request)).extracting(v -> v.getPropertyPath().toString())
                    .containsExactly("sideEffects");
        }
    }
}
