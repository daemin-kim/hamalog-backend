package com.Hamalog.domain.medication;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 초 단위(DATETIME) 컬럼에 넣는 시각은 초 아래를 버린다 - finished_at(V13)·real_take_time(V1).
 * MySQL 은 TIME_TRUNCATE_FRACTIONAL 로 버려 저장해, 예전에는 저장 직후 응답과 다시 읽은 값이 달랐다.
 */
@DisplayName("초 단위 시각 컬럼 (복용 끝낸 시각·실제 복용 시각)")
class SecondPrecisionTimesTest {

    private static final LocalDateTime WITH_FRACTION = LocalDateTime.of(2026, 11, 29, 9, 10, 0, 789_000_000);
    private static final LocalDateTime SECONDS = LocalDateTime.of(2026, 11, 29, 9, 10, 0);

    @Test
    @DisplayName("복용 끝내기: finishedAt 은 초까지")
    void finishTruncates() {
        MedicationSchedule schedule = new MedicationSchedule(
                null, "혈압약", null, null, null, LocalDate.of(2026, 11, 20), 30, 1, AlarmType.SOUND);

        schedule.finish(WITH_FRACTION);

        assertThat(schedule.getFinishedAt()).isEqualTo(SECONDS);
    }

    @Test
    @DisplayName("복약 기록: 만들 때·고칠 때·먹음 표시 모두 realTakeTime 은 초까지 (null 은 그대로)")
    void recordTruncates() {
        MedicationSchedule schedule = new MedicationSchedule(
                null, "혈압약", null, null, null, LocalDate.of(2026, 11, 20), 30, 1, AlarmType.SOUND);
        MedicationTime time = schedule.addMedicationTime(LocalTime.of(9, 0));

        MedicationRecord record = new MedicationRecord(schedule, time, LocalDate.of(2026, 11, 29), true, WITH_FRACTION);
        assertThat(record.getRealTakeTime()).isEqualTo(SECONDS);

        record.update(true, WITH_FRACTION.plusMinutes(1));
        assertThat(record.getRealTakeTime()).isEqualTo(SECONDS.plusMinutes(1));

        record.markAsTaken(WITH_FRACTION.plusMinutes(2));
        assertThat(record.getRealTakeTime()).isEqualTo(SECONDS.plusMinutes(2));

        record.update(false, null);
        assertThat(record.getRealTakeTime()).isNull();
    }
}
