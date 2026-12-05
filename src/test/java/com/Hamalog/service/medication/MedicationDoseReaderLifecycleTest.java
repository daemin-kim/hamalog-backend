package com.Hamalog.service.medication;

import static com.Hamalog.service.medication.MedicationDoseFixtures.member;
import static com.Hamalog.service.medication.MedicationDoseFixtures.schedule;
import static com.Hamalog.service.medication.MedicationDoseFixtures.time;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.MedicationDose;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.domain.member.Member;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("회차 펼치기 - 복용 끝내기·시각 추가 시점")
class MedicationDoseReaderLifecycleTest {

    private static final LocalDate START = LocalDate.of(2026, 11, 20);
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);

    private final MedicationDoseReader reader = new MedicationDoseReader(
            mock(MedicationScheduleRepository.class), mock(MedicationRecordRepository.class), DosePolicy.defaultPolicy());

    private List<MedicationDose> expand(MedicationSchedule schedule) {
        return reader.expand(List.of(schedule), List.of(), START, NOW.toLocalDate(), NOW);
    }

    @Test
    @DisplayName("복용을 끝낸 약은 끝낸 시각 전의 회차만 남는다 (기록·통계 보존)")
    void finishedScheduleKeepsHistoryUntilFinish() {
        Member member = member(1L);
        MedicationSchedule schedule = schedule(10L, member, "타이레놀", START, 30);
        time(schedule, 100L, LocalTime.of(9, 0));

        schedule.finish(LocalDateTime.of(2026, 11, 25, 12, 0));

        List<MedicationDose> doses = expand(schedule);
        assertThat(doses).extracting(MedicationDose::date)
                .containsExactly(
                        LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 22),
                        LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 24), LocalDate.of(2026, 11, 25));
    }

    @Test
    @DisplayName("끝낸 시각을 모르는 비활성 스케줄(예전 데이터)은 회차에서 빠진다")
    void legacyInactiveScheduleIsExcluded() {
        MedicationSchedule schedule = schedule(11L, member(1L), "오메가3", START, 30);
        time(schedule, 101L, LocalTime.of(9, 0));
        ReflectionTestUtils.setField(schedule, "isActive", false);

        assertThat(expand(schedule)).isEmpty();
    }

    @Test
    @DisplayName("끝낸 날 다시 복용하면 시각을 그대로 두고 끝낸 시각만 지운다 (그날 회차가 그대로 돌아온다)")
    void resumeOnFinishDayKeepsTimes() {
        MedicationSchedule schedule = schedule(12L, member(1L), "비타민", START, 30);
        MedicationTime morning = time(schedule, 102L, LocalTime.of(9, 0));
        schedule.finish(LocalDateTime.of(2026, 11, 29, 8, 0));

        List<MedicationTime> resumed = schedule.resume(NOW);

        assertThat(resumed).isEmpty();
        assertThat(schedule.getFinishedAt()).isNull();
        assertThat(morning.isDeleted()).isFalse();
        assertThat(expand(schedule)).hasSize(10); // 11/20 ~ 11/29
    }

    @Test
    @DisplayName("날이 바뀐 뒤 다시 복용하면 쉰 기간에는 회차가 없고, 같은 시각이 오늘부터 새로 생긴다 (끝내기 전 미리 기록한 끝낸 날 회차는 남음)")
    void resumeAfterDaysSkipsPausedPeriod() {
        MedicationSchedule schedule = schedule(14L, member(1L), "혈압약", START, 30);
        MedicationTime morning = time(schedule, 105L, LocalTime.of(9, 0));
        MedicationTime evening = time(schedule, 106L, LocalTime.of(20, 0));
        schedule.finish(LocalDateTime.of(2026, 11, 24, 12, 0)); // 11/24 09:00 뒤, 20:00 전

        List<MedicationTime> resumed = schedule.resume(NOW);

        assertThat(resumed).extracting(MedicationTime::getTakeTime)
                .containsExactly(LocalTime.of(9, 0), LocalTime.of(20, 0));
        assertThat(resumed).extracting(MedicationTime::getEffectiveFrom).containsOnly(NOW.toLocalDate());
        assertThat(resumed).extracting(MedicationTime::getCreatedAt).containsOnly(NOW);
        assertThat(morning.getDeletedAt()).isEqualTo(LocalDateTime.of(2026, 11, 24, 12, 0));
        assertThat(evening.getDeletedAt()).as("끝낸 시각에서 끝낸다 (끝낸 날 20:00 은 기록이 있을 때만 남음)")
                .isEqualTo(LocalDateTime.of(2026, 11, 24, 12, 0));
        // 끝낸 날 20:00 을 미리 기록해 둔 경우 - 그 회차는 남는다
        var lateRecord = MedicationDoseFixtures.record(900L, schedule, evening, LocalDate.of(2026, 11, 24), true,
                LocalDateTime.of(2026, 11, 24, 11, 0));
        List<MedicationDose> doses = reader.expand(List.of(schedule), List.of(lateRecord), START, NOW.toLocalDate(), NOW);
        assertThat(doses).extracting(MedicationDose::date).doesNotContain(
                LocalDate.of(2026, 11, 25), LocalDate.of(2026, 11, 26), LocalDate.of(2026, 11, 27), LocalDate.of(2026, 11, 28));
        assertThat(doses).filteredOn(dose -> dose.date().equals(LocalDate.of(2026, 11, 24))).hasSize(2);
        assertThat(doses).filteredOn(dose -> dose.date().equals(NOW.toLocalDate()))
                .extracting(dose -> dose.time().getTakeTime())
                .containsExactly(LocalTime.of(9, 0), LocalTime.of(20, 0));
    }

    @Test
    @DisplayName("다시 복용 뒤 끝낸 날의 끝낸 뒤 회차 기록을 취소하면 회차도 사라진다 - 놓침으로 되살아나지 않음 (리뷰)")
    void cancellingLateFinishDayRecordAfterResumeLeavesNoMissedDose() {
        MedicationSchedule schedule = schedule(16L, member(1L), "혈압약", START, 30);
        MedicationTime evening = time(schedule, 109L, LocalTime.of(20, 0));
        schedule.finish(LocalDateTime.of(2026, 11, 24, 12, 0));
        schedule.resume(NOW);

        List<MedicationDose> finishDay = expand(schedule).stream()
                .filter(dose -> dose.date().equals(LocalDate.of(2026, 11, 24))).toList();
        assertThat(finishDay).as("기록 없는 끝낸 뒤 회차는 없다").isEmpty();
        assertThat(schedule.hasDose(evening, LocalDate.of(2026, 11, 24), true)).as("기록이 있으면 남는다").isTrue();
    }

    @Test
    @DisplayName("다시 복용: 쉬는 동안 지운 시각도 끝낸 시각까지로 줄이고, 오늘부터로 넣은 시각도 다시 복용한 시각 기준으로 바꾼다 (내일부터인 시각은 그대로)")
    void resumeTrimsTimesChangedWhilePaused() {
        MedicationSchedule schedule = schedule(15L, member(1L), "항생제", START, 30);
        MedicationTime old = time(schedule, 107L, LocalTime.of(8, 0));
        schedule.finish(LocalDateTime.of(2026, 11, 24, 12, 0));
        old.delete(LocalDateTime.of(2026, 11, 29, 4, 0)); // 쉬는 동안 지움 (오늘 04:00)
        MedicationTime added = time(schedule, 108L, LocalTime.of(9, 0));
        ReflectionTestUtils.setField(added, "effectiveFrom", NOW.toLocalDate()); // 오늘 새로 넣은 시각
        MedicationTime tomorrow = time(schedule, 109L, LocalTime.of(21, 0));
        ReflectionTestUtils.setField(tomorrow, "effectiveFrom", NOW.toLocalDate().plusDays(1));

        List<MedicationTime> resumed = schedule.resume(NOW);

        assertThat(old.getDeletedAt()).isEqualTo(LocalDateTime.of(2026, 11, 24, 12, 0));
        assertThat(added.isDeleted()).as("오늘 09:00 이 놓침이 되지 않게 다시 만든다").isTrue();
        assertThat(resumed).singleElement().satisfies(copy -> {
            assertThat(copy.getTakeTime()).isEqualTo(LocalTime.of(9, 0));
            assertThat(copy.getCreatedAt()).isEqualTo(NOW);
        });
        assertThat(tomorrow.isDeleted()).isFalse();
        assertThat(expand(schedule)).filteredOn(dose -> dose.date().isAfter(LocalDate.of(2026, 11, 24)))
                .extracting(MedicationDose::date).containsExactly(NOW.toLocalDate());
    }

    @Test
    @DisplayName("복용 중에 추가한 시각은 적용일 전 날짜에 회차를 만들지 않는다")
    void timeAddedLaterHasNoPastDoses() {
        MedicationSchedule schedule = schedule(13L, member(1L), "항생제", START, 30);
        time(schedule, 103L, LocalTime.of(8, 0));
        MedicationTime added = time(schedule, 104L, LocalTime.of(20, 0));
        ReflectionTestUtils.setField(added, "effectiveFrom", LocalDate.of(2026, 11, 28));

        List<MedicationDose> doses = expand(schedule);

        assertThat(doses).filteredOn(d -> d.plannedAt().toLocalTime().equals(LocalTime.of(20, 0)))
                .extracting(MedicationDose::date)
                .containsExactly(LocalDate.of(2026, 11, 28), LocalDate.of(2026, 11, 29));
        assertThat(doses).filteredOn(d -> d.plannedAt().toLocalTime().equals(LocalTime.of(8, 0))).hasSize(10);
    }
}
