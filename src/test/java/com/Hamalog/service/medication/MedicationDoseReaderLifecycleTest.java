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
    @DisplayName("다시 복용하면 끝낸 시각이 지워져 전체 기간이 다시 회차가 된다")
    void resumeClearsFinish() {
        MedicationSchedule schedule = schedule(12L, member(1L), "비타민", START, 30);
        time(schedule, 102L, LocalTime.of(9, 0));
        schedule.finish(LocalDateTime.of(2026, 11, 22, 12, 0));

        schedule.activate();

        assertThat(schedule.getFinishedAt()).isNull();
        assertThat(expand(schedule)).hasSize(10); // 11/20 ~ 11/29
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
