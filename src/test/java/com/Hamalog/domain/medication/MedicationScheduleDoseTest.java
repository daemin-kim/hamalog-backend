package com.Hamalog.domain.medication;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("MedicationSchedule 회차 관련 도메인 로직 테스트")
class MedicationScheduleDoseTest {

    private static final LocalDate START = LocalDate.of(2026, 11, 25);

    private MedicationSchedule schedule(int days) {
        return new MedicationSchedule(null, "혈압약", "하마내과", START, null, START, days, 2, AlarmType.SOUND);
    }

    @Test
    @DisplayName("복약 기간은 시작일부터 시작일 + 처방일수 - 1 까지 (양 끝 포함)")
    void isWithinPeriod() {
        MedicationSchedule schedule = schedule(7);

        assertThat(schedule.isWithinPeriod(START.minusDays(1))).isFalse();
        assertThat(schedule.isWithinPeriod(START)).isTrue();
        assertThat(schedule.isWithinPeriod(START.plusDays(6))).isTrue();
        assertThat(schedule.isWithinPeriod(START.plusDays(7))).isFalse();
    }

    @Test
    @DisplayName("전체 회차 수 = 처방일수 × 복용 시각 수")
    void totalDoseCount() {
        MedicationSchedule schedule = schedule(14);
        schedule.addMedicationTime(LocalTime.of(9, 0));
        schedule.addMedicationTime(LocalTime.of(21, 0));

        assertThat(schedule.getTotalDoseCount()).isEqualTo(28);
    }

    @Test
    @DisplayName("전체 회차 수는 실제 회차 기준: 지운 시각은 지우기 전 회차까지 센다")
    void totalDoseCountWithDeletedTime() {
        MedicationSchedule schedule = schedule(7);
        schedule.addMedicationTime(LocalTime.of(9, 0));
        MedicationTime evening = schedule.addMedicationTime(LocalTime.of(21, 0));
        evening.delete(LocalDate.of(2026, 11, 27).atTime(15, 0));

        // 아침 7 + 저녁은 삭제 전 25·26일 2회
        assertThat(schedule.getTotalDoseCount()).isEqualTo(9);
    }
}
