package com.Hamalog.domain.medication;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 회차 기록 규칙 {@link MedicationSchedule#acceptsRecord} - 오늘 회차의 [되돌리기] 예외 (UX D50·R4-008, 리뷰 M1·L3).
 * 오늘 = 2026-11-29 (04:00 기준 논리적 날짜), 시각을 지우거나 바꾸면 deleted_at = 그날 04:00.
 */
@DisplayName("회차 기록 규칙 - 지운·바꾼 시각과 복용을 끝낸 날의 [되돌리기]")
class MedicationScheduleAcceptsRecordTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
    private static final LocalDateTime TODAY_START = TODAY.atTime(DosePolicy.DAY_START);
    private static final LocalTime EIGHT = LocalTime.of(8, 0);

    private final MedicationSchedule schedule =
            new MedicationSchedule(null, "혈압약", null, null, null, TODAY.minusDays(5), 14, 1, AlarmType.SOUND);

    private MedicationTime time(LocalTime takeTime, LocalDate effectiveFrom, LocalDateTime createdAt) {
        MedicationTime time = new MedicationTime(schedule, takeTime, effectiveFrom, createdAt);
        schedule.getMedicationTimes().add(time);
        return time;
    }

    @Test
    @DisplayName("기록이 있던 08:00 을 오늘 지움 → 기록 취소 → 오늘 [되돌리기]는 받는다 (D50), 어제 날짜·내일부터는 아님")
    void undoAfterDeletingRecordedTime() {
        MedicationTime eight = time(EIGHT, null, TODAY.minusDays(6).atStartOfDay());
        eight.retire(TODAY_START, true);

        assertThat(schedule.acceptsRecord(eight, TODAY, false, TODAY)).isTrue();
        assertThat(schedule.acceptsRecord(eight, TODAY, false, TODAY.plusDays(1))).as("지운 날이 지나면").isFalse();
        assertThat(schedule.acceptsRecord(eight, TODAY.minusDays(1), false, TODAY)).as("어제 회차는 원래 있음").isTrue();
    }

    @Test
    @DisplayName("M1-A: 기록이 없던 08:00 을 지우면 [되돌리기]를 받지 않는다 (다시 넣은 08:00 과 회차가 둘이 되지 않게)")
    void noUndoForTimeEndedWithoutRecord() {
        MedicationTime eight = time(EIGHT, null, TODAY.minusDays(6).atStartOfDay());
        eight.retire(TODAY_START, false);
        MedicationTime reAdded = time(EIGHT, TODAY, TODAY.atTime(10, 0));

        assertThat(schedule.acceptsRecord(eight, TODAY, false, TODAY)).isFalse();
        assertThat(schedule.acceptsRecord(reAdded, TODAY, false, TODAY)).isTrue();
    }

    @Test
    @DisplayName("기록이 있던 08:00 을 지우고 08:00 을 다시 넣었으면(오늘부터) 옛 08:00 의 [되돌리기]는 받지 않는다, 내일부터면 받는다")
    void reAddedSameTimeBlocksUndo() {
        MedicationTime eight = time(EIGHT, null, TODAY.minusDays(6).atStartOfDay());
        eight.retire(TODAY_START, true);
        MedicationTime reAdded = time(EIGHT, TODAY.plusDays(1), TODAY.atTime(10, 0));
        assertThat(schedule.acceptsRecord(eight, TODAY, false, TODAY)).as("다시 넣은 08:00 은 내일부터").isTrue();

        reAdded.retire(TODAY_START, false);   // 내일부터인 것을 지움 → 다시 오늘부터로 넣음
        time(EIGHT, TODAY, TODAY.atTime(11, 0));
        assertThat(schedule.acceptsRecord(eight, TODAY, false, TODAY)).isFalse();
        assertThat(schedule.acceptsRecord(eight, TODAY, true, TODAY)).as("남아 있는 기록의 수정·취소는 그대로").isTrue();
    }

    @Test
    @DisplayName("다시 넣은 08:00 도 기록하고 지웠으면(둘 다 기록 취소) 나중에 생긴 쪽만 [되돌리기] - 오늘 08:00 은 하나")
    void onlyLatestOfTwoEndedSameTimesIsUndoable() {
        MedicationTime first = time(EIGHT, null, TODAY.minusDays(6).atStartOfDay());
        first.retire(TODAY_START, true);
        MedicationTime second = time(EIGHT, TODAY, TODAY.atTime(10, 0));
        second.retire(TODAY_START, true);

        assertThat(schedule.acceptsRecord(first, TODAY, false, TODAY)).isFalse();
        assertThat(schedule.acceptsRecord(second, TODAY, false, TODAY)).isTrue();
    }

    @Test
    @DisplayName("기록한 08:00 을 09:00 으로 바꿈(09:00 은 내일부터) → 08:00 취소 → [되돌리기] 받음, 다른 시각은 막지 않는다")
    void undoAfterEditingRecordedTime() {
        MedicationTime eight = time(EIGHT, null, TODAY.minusDays(6).atStartOfDay());
        eight.retire(TODAY_START, true);
        time(LocalTime.of(9, 0), TODAY.plusDays(1), TODAY.atTime(10, 0));

        assertThat(schedule.acceptsRecord(eight, TODAY, false, TODAY)).isTrue();
    }

    @Test
    @DisplayName("처음부터 없던 시각(D49 erase)은 받지 않는다")
    void erasedTimeIsNeverUndoable() {
        MedicationTime eight = time(EIGHT, null, TODAY.atTime(9, 0));
        eight.erase();

        assertThat(schedule.acceptsRecord(eight, TODAY, false, TODAY)).isFalse();
    }

    @Test
    @DisplayName("L3: 이틀 전에 지운(그날 기록 없음) 시각은 오늘 복용을 끝내도 그날 회차를 받지 않는다 - 끝낸 날 예외는 오늘 회차만")
    void finishDayExceptionOnlyForTodaysDose() {
        MedicationTime eight = time(EIGHT, null, TODAY.minusDays(6).atStartOfDay());
        eight.retire(TODAY.minusDays(2).atTime(DosePolicy.DAY_START), false);
        MedicationTime evening = time(LocalTime.of(20, 0), null, TODAY.minusDays(6).atStartOfDay());
        schedule.finish(TODAY.atTime(12, 0));

        assertThat(schedule.acceptsRecord(eight, TODAY.minusDays(2), false, TODAY)).isFalse();
        assertThat(schedule.acceptsRecord(eight, TODAY.minusDays(3), false, TODAY)).as("지우기 전 회차").isTrue();
        // 끝낸 날 예외 (R4-008): 끝낸 뒤 예정이던 오늘 20:00 은 [되돌리기]로 받는다
        assertThat(schedule.acceptsRecord(evening, TODAY, false, TODAY)).isTrue();
        assertThat(schedule.acceptsRecord(evening, TODAY, false, TODAY.plusDays(1))).as("끝낸 날이 지나면").isFalse();
    }

    @Test
    @DisplayName("오늘 기록 없이 지운 시각은 오늘 복용을 끝냈어도 끝낸 날 예외로 받지 않는다 (지운 시각 규칙이 먼저)")
    void timeEndedWithoutRecordNotReopenedByFinish() {
        MedicationTime eight = time(EIGHT, null, TODAY.minusDays(6).atStartOfDay());
        eight.retire(TODAY_START, false);
        schedule.finish(TODAY.atTime(12, 0));

        assertThat(schedule.acceptsRecord(eight, TODAY, false, TODAY)).isFalse();
    }
}
