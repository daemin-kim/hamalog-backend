package com.Hamalog.domain.medication;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("회차 순번 (홈 '(n/전체)')")
class MedicationScheduleDoseIndexTest {

    private static final LocalDate START = LocalDate.of(2026, 11, 20);

    private MedicationSchedule schedule(int days) {
        return new MedicationSchedule(null, "타이레놀", null, null, null, START, days, 3, AlarmType.SOUND);
    }

    @Test
    @DisplayName("시작일·하루 안 순서대로 1부터 센다 (기록과 무관)")
    void indexBySchedulePosition() {
        MedicationSchedule s = schedule(7);
        MedicationTime morning = s.addMedicationTime(LocalTime.of(8, 0));
        MedicationTime lunch = s.addMedicationTime(LocalTime.of(13, 0));
        MedicationTime evening = s.addMedicationTime(LocalTime.of(19, 0));

        assertThat(s.getTotalDoseCount()).isEqualTo(21);
        assertThat(s.doseIndexOf(START, morning)).isEqualTo(1);
        assertThat(s.doseIndexOf(START, evening)).isEqualTo(3);
        assertThat(s.doseIndexOf(START.plusDays(1), lunch)).isEqualTo(5);
        assertThat(s.doseIndexOf(START.plusDays(6), evening)).isEqualTo(21);
    }

    @Test
    @DisplayName("04:00 이전 시각은 그 날의 마지막 회차로 센다")
    void lateNightTimeIsLastOfDay() {
        MedicationSchedule s = schedule(3);
        MedicationTime night = s.addMedicationTime(LocalTime.of(1, 0));
        MedicationTime morning = s.addMedicationTime(LocalTime.of(9, 0));

        assertThat(s.doseIndexOf(START, morning)).isEqualTo(1);
        assertThat(s.doseIndexOf(START, night)).isEqualTo(2);
    }

    @Test
    @DisplayName("삭제된 시각은 전체 회차 수에서 빠지고 남은 시각 기준으로 다시 센다")
    void deletedTimeExcluded() {
        MedicationSchedule s = schedule(5);
        MedicationTime morning = s.addMedicationTime(LocalTime.of(8, 0));
        MedicationTime evening = s.addMedicationTime(LocalTime.of(20, 0));
        morning.delete(LocalDateTime.of(2026, 11, 22, 12, 0));

        assertThat(s.getTotalDoseCount()).isEqualTo(5);
        assertThat(s.doseIndexOf(START.plusDays(2), evening)).isEqualTo(3);
    }
}
