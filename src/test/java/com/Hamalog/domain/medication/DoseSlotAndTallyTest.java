package com.Hamalog.domain.medication;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("DoseSlot·DoseStatus·DoseTally 테스트")
class DoseSlotAndTallyTest {

    @Nested
    @DisplayName("시간대 (DoseSlot)")
    class Slot {

        @Test
        @DisplayName("아침 04:00–10:59 / 점심 11:00–16:59 / 저녁 17:00–03:59")
        void boundaries() {
            assertThat(DoseSlot.of(LocalTime.of(4, 0))).isEqualTo(DoseSlot.MORNING);
            assertThat(DoseSlot.of(LocalTime.of(10, 59))).isEqualTo(DoseSlot.MORNING);
            assertThat(DoseSlot.of(LocalTime.of(11, 0))).isEqualTo(DoseSlot.LUNCH);
            assertThat(DoseSlot.of(LocalTime.of(16, 59))).isEqualTo(DoseSlot.LUNCH);
            assertThat(DoseSlot.of(LocalTime.of(17, 0))).isEqualTo(DoseSlot.EVENING);
            assertThat(DoseSlot.of(LocalTime.of(23, 59))).isEqualTo(DoseSlot.EVENING);
        }

        @Test
        @DisplayName("자정~03:59 새벽 시각은 (전날) 저녁")
        void earlyMorningIsEvening() {
            assertThat(DoseSlot.of(LocalTime.MIDNIGHT)).isEqualTo(DoseSlot.EVENING);
            assertThat(DoseSlot.of(LocalTime.of(3, 59))).isEqualTo(DoseSlot.EVENING);
        }
    }

    @Nested
    @DisplayName("상태 분류 (DoseStatus)")
    class Status {

        @Test
        @DisplayName("분자는 TAKEN·TAKEN_LATE, 분모는 여기에 SKIPPED·MISSED 추가")
        void numeratorAndDenominator() {
            assertThat(Arrays.stream(DoseStatus.values()).filter(DoseStatus::isTaken))
                    .containsExactlyInAnyOrder(DoseStatus.TAKEN, DoseStatus.TAKEN_LATE);
            assertThat(Arrays.stream(DoseStatus.values()).filter(DoseStatus::isCounted))
                    .containsExactlyInAnyOrder(DoseStatus.TAKEN, DoseStatus.TAKEN_LATE,
                            DoseStatus.SKIPPED, DoseStatus.MISSED);
        }
    }

    @Nested
    @DisplayName("집계 (DoseTally)")
    class Tally {

        private MedicationDose dose(DoseStatus status) {
            return new MedicationDose(null, null, LocalDate.of(2026, 11, 29), null, DoseSlot.MORNING, null, status);
        }

        @Test
        @DisplayName("UPCOMING·DUE 는 전체 회차에만 들어가고 이행률 분모에서 빠진다")
        void excludesNotYetDue() {
            DoseTally tally = DoseTally.of(List.of(
                    dose(DoseStatus.TAKEN), dose(DoseStatus.TAKEN_LATE), dose(DoseStatus.TAKEN),
                    dose(DoseStatus.TAKEN), dose(DoseStatus.MISSED),
                    dose(DoseStatus.UPCOMING), dose(DoseStatus.DUE)));

            assertThat(tally.scheduled()).isEqualTo(7);
            assertThat(tally.takenTotal()).isEqualTo(4);
            assertThat(tally.counted()).isEqualTo(5);
            assertThat(tally.rate()).isEqualTo(80.0);
        }

        @Test
        @DisplayName("SKIPPED 와 MISSED 는 둘 다 이행률을 낮춘다")
        void skippedAndMissedLowerRate() {
            DoseTally tally = DoseTally.of(List.of(
                    dose(DoseStatus.TAKEN), dose(DoseStatus.SKIPPED), dose(DoseStatus.MISSED)));

            assertThat(tally.skipped()).isEqualTo(1);
            assertThat(tally.missed()).isEqualTo(1);
            assertThat(tally.rate()).isEqualTo(33.3);
        }

        @Test
        @DisplayName("분모가 0 이면 이행률 0.0")
        void zeroDenominator() {
            assertThat(DoseTally.of(List.of(dose(DoseStatus.UPCOMING))).rate()).isEqualTo(0.0);
            assertThat(DoseTally.EMPTY.rate()).isEqualTo(0.0);
        }
    }
}
