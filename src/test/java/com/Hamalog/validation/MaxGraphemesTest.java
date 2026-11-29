package com.Hamalog.validation;

import static org.assertj.core.api.Assertions.assertThat;

import com.Hamalog.dto.medication.request.MedicationScheduleGroupCreateRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("글자 수 = 보이는 글자(grapheme) 수 (QA-015)")
class MaxGraphemesTest {

    private static final String PILL = "💊";                       // UTF-16 2
    private static final String FAMILY = "👨‍👩‍👧‍👦";              // ZWJ 가족 이모지, UTF-16 11
    private static final String FLAG = "🇰🇷";                      // 국기, UTF-16 4
    private static final String SKIN = "👍🏽";                      // 피부색, UTF-16 4
    private static final String KEYCAP = "1️⃣";                    // 키캡, UTF-16 3
    private static final String COMBINING = "é";             // é (결합 문자), UTF-16 2

    @Nested
    @DisplayName("TextLength.graphemes")
    class Count {

        @Test
        @DisplayName("이모지·ZWJ 이모지·국기·피부색·키캡·결합 문자는 각각 한 글자 (String.length() 와 다름)")
        void emojiAreOneEach() {
            assertThat(TextLength.graphemes(PILL)).isEqualTo(1);
            assertThat(PILL.length()).isEqualTo(2);
            assertThat(TextLength.graphemes(FAMILY)).isEqualTo(1);
            assertThat(FAMILY.length()).isEqualTo(11);
            assertThat(TextLength.graphemes(FLAG)).isEqualTo(1);
            assertThat(TextLength.graphemes(SKIN)).isEqualTo(1);
            assertThat(TextLength.graphemes(KEYCAP)).isEqualTo(1);
            assertThat(TextLength.graphemes(COMBINING)).isEqualTo(1);
            assertThat(TextLength.graphemes("영양제 " + PILL + FAMILY)).isEqualTo(6);
            assertThat(TextLength.graphemes(null)).isZero();
            assertThat(TextLength.graphemes("")).isZero();
        }

        @Test
        @DisplayName("한도 안이어도 결합 문자를 남용해 UTF-16 길이가 한도 × 8 을 넘으면 거절 (컬럼 크기 보장)")
        void abuseGuard() {
            String zalgo = "a" + "́".repeat(200);   // 보이는 글자 1개, UTF-16 201

            assertThat(TextLength.graphemes(zalgo)).isEqualTo(1);
            assertThat(TextLength.fits(zalgo, 20)).isFalse();
            assertThat(TextLength.fits(FAMILY.repeat(14), 20)).as("가족 이모지 14개 = 154 단위 ≤ 160").isTrue();
            assertThat(TextLength.columnLength(20)).isEqualTo(160);
        }
    }

    @Nested
    @DisplayName("@MaxGraphemes")
    class Constraint {

        private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

        @Test
        @DisplayName("이모지 20개 그룹 이름은 통과 (예전 @Size 는 UTF-16 40 이라 거절), 21개는 거절")
        void groupNameWithEmoji() {
            assertThat(violations(PILL.repeat(20))).isEmpty();
            assertThat(violations(FAMILY.repeat(10) + FLAG.repeat(5) + SKIN.repeat(5))).isEmpty();
            assertThat(violations(PILL.repeat(21))).extracting(v -> v.getPropertyPath().toString()).containsExactly("name");
        }

        @Test
        @DisplayName("설명 100자: 한글·이모지 섞어 100자 통과, 101자 거절 + 한도 메시지")
        void description() {
            String hundred = "가".repeat(60) + PILL.repeat(20) + FAMILY.repeat(10) + KEYCAP.repeat(10);
            assertThat(TextLength.graphemes(hundred)).isEqualTo(100);

            assertThat(validator.validate(new MedicationScheduleGroupCreateRequest("영양제", hundred, null))).isEmpty();
            Set<ConstraintViolation<MedicationScheduleGroupCreateRequest>> over =
                    validator.validate(new MedicationScheduleGroupCreateRequest("영양제", hundred + "나", null));
            assertThat(over).singleElement().satisfies(v -> assertThat(v.getMessage()).contains("100자"));
        }

        private Set<ConstraintViolation<MedicationScheduleGroupCreateRequest>> violations(String name) {
            return validator.validate(new MedicationScheduleGroupCreateRequest(name, null, null));
        }
    }
}
