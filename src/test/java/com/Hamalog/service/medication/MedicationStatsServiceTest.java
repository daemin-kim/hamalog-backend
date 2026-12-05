package com.Hamalog.service.medication;

import static com.Hamalog.service.medication.MedicationDoseFixtures.clockAt;
import static com.Hamalog.service.medication.MedicationDoseFixtures.member;
import static com.Hamalog.service.medication.MedicationDoseFixtures.record;
import static com.Hamalog.service.medication.MedicationDoseFixtures.schedule;
import static com.Hamalog.service.medication.MedicationDoseFixtures.time;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.medication.response.MedicationAdherenceResponse;
import com.Hamalog.dto.medication.response.MedicationAdherenceResponse.DailyAdherenceStat;
import com.Hamalog.dto.medication.response.MedicationSummaryResponse;
import com.Hamalog.dto.medication.response.MedicationSummaryResponse.ScheduleSummary;
import com.Hamalog.exception.member.MemberNotFoundException;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.repository.member.MemberRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("MedicationStatsService 테스트 (회차 상태 기준)")
class MedicationStatsServiceTest {

    private static final Long MEMBER_ID = 1L;
    // 2026-11-29 은 일요일 → 이번 주는 11-23(월) ~ 11-29
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
    private static final LocalDateTime NOW = TODAY.atTime(12, 0);

    @Mock
    private MedicationRecordRepository medicationRecordRepository;

    @Mock
    private MedicationScheduleRepository medicationScheduleRepository;

    @Mock
    private MemberRepository memberRepository;

    private MedicationStatsService medicationStatsService;

    private MedicationSchedule schedule;
    private MedicationTime morning;
    private MedicationTime evening;

    @BeforeEach
    void setUp() {
        MedicationDoseReader reader = new MedicationDoseReader(
                medicationScheduleRepository, medicationRecordRepository, DosePolicy.defaultPolicy());
        medicationStatsService = new MedicationStatsService(memberRepository, reader, clockAt(NOW));

        Member member = member(MEMBER_ID);
        // 11-27 시작, 09:00 / 20:00 하루 2회
        schedule = schedule(101L, member, "혈압약", TODAY.minusDays(2), 30);
        morning = time(schedule, 11L, LocalTime.of(9, 0));
        evening = time(schedule, 12L, LocalTime.of(20, 0));
    }

    private DailyAdherenceStat day(MedicationAdherenceResponse response, LocalDate date) {
        return response.dailyStats().stream().filter(s -> s.date().equals(date)).findFirst().orElseThrow();
    }

    @Nested
    @DisplayName("복약 이행률 조회")
    class GetAdherence {

        @Test
        @DisplayName("성공: 안 먹음 기록과 기록 없는 지난 회차 모두 이행률을 낮춘다")
        void success_skippedAndMissingRecordBothLowerRate() {
            // given
            // 11-27: 09:00 복용, 20:00 안 먹음(SKIPPED)
            // 11-28: 09:00 복용, 20:00 기록 없음(MISSED)
            // 11-29(오늘 12:00): 09:00 기록 없음(MISSED, 11:00 경과), 20:00 아직(UPCOMING → 제외)
            LocalDate d1 = TODAY.minusDays(2);
            LocalDate d2 = TODAY.minusDays(1);
            when(memberRepository.existsById(MEMBER_ID)).thenReturn(true);
            when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID)).thenReturn(List.of(schedule));
            when(medicationRecordRepository.findByMemberIdAndScheduledDateBetween(MEMBER_ID, d1, TODAY))
                    .thenReturn(List.of(
                            record(1L, schedule, morning, d1, true, d1.atTime(9, 5)),
                            record(2L, schedule, evening, d1, false, null),
                            record(3L, schedule, morning, d2, true, d2.atTime(9, 0))));

            // when: 종료일이 미래여도 오늘까지만 분모에 들어간다
            MedicationAdherenceResponse result =
                    medicationStatsService.getAdherence(MEMBER_ID, d1, TODAY.plusDays(3));

            // then
            assertThat(result.totalScheduled()).isEqualTo(5);
            assertThat(result.totalTaken()).isEqualTo(2);
            assertThat(result.adherenceRate()).isEqualTo(40.0);

            assertThat(day(result, d1)).extracting(DailyAdherenceStat::scheduled, DailyAdherenceStat::taken)
                    .containsExactly(2, 1);
            assertThat(day(result, d2)).extracting(DailyAdherenceStat::scheduled, DailyAdherenceStat::taken)
                    .containsExactly(2, 1);
            assertThat(day(result, TODAY)).extracting(DailyAdherenceStat::scheduled, DailyAdherenceStat::taken,
                    DailyAdherenceStat::rate).containsExactly(1, 0, 0.0);
            assertThat(day(result, TODAY.plusDays(1)).scheduled()).isZero();
            assertThat(result.dailyStats()).hasSize(6);

            // 시간이 지난 회차가 있는데 하나도 안 먹은 날만 미복용 날짜
            assertThat(result.missedDates()).containsExactly(TODAY);
        }

        @Test
        @DisplayName("성공: 이행률은 100% 를 넘지 않는다 (예정 회차가 아닌 기록은 세지 않음)")
        void success_rateNeverExceeds100() {
            // given: 모든 회차 복용 + 복약 기간 밖 날짜의 기록(예정 회차 아님)
            LocalDate d1 = TODAY.minusDays(2);
            LocalDate d2 = TODAY.minusDays(1);
            when(memberRepository.existsById(MEMBER_ID)).thenReturn(true);
            when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID)).thenReturn(List.of(schedule));
            when(medicationRecordRepository.findByMemberIdAndScheduledDateBetween(eq(MEMBER_ID), any(), any()))
                    .thenReturn(List.of(
                            record(1L, schedule, morning, d1, true, d1.atTime(9, 0)),
                            record(2L, schedule, evening, d1, true, d1.atTime(20, 0)),
                            record(3L, schedule, morning, d2, true, d2.atTime(9, 0)),
                            record(4L, schedule, evening, d2, true, d2.atTime(20, 0)),
                            record(5L, schedule, morning, TODAY, true, TODAY.atTime(9, 0)),
                            record(6L, schedule, morning, d1.minusDays(5), true, d1.minusDays(5).atTime(9, 0))));

            // when
            MedicationAdherenceResponse result =
                    medicationStatsService.getAdherence(MEMBER_ID, d1.minusDays(10), TODAY);

            // then
            assertThat(result.totalScheduled()).isEqualTo(5);
            assertThat(result.totalTaken()).isEqualTo(5);
            assertThat(result.adherenceRate()).isEqualTo(100.0);
            assertThat(result.missedDates()).isEmpty();
        }

        @Test
        @DisplayName("성공: 활성 스케줄이 없으면 0")
        void success_noSchedules() {
            // given
            when(memberRepository.existsById(MEMBER_ID)).thenReturn(true);
            when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID)).thenReturn(List.of());

            // when
            MedicationAdherenceResponse result = medicationStatsService.getAdherence(
                    MEMBER_ID, LocalDate.of(2025, 1, 1), LocalDate.of(2025, 1, 7));

            // then
            assertThat(result.totalScheduled()).isZero();
            assertThat(result.totalTaken()).isZero();
            assertThat(result.adherenceRate()).isEqualTo(0.0);
            assertThat(result.dailyStats()).hasSize(7);
        }

        @Test
        @DisplayName("실패: 시작일 > 종료일, 366일 초과는 INVALID_QUERY_RANGE (회원 조회 전에 거절)")
        void fail_invalidRange() {
            assertThatThrownBy(() -> medicationStatsService.getAdherence(MEMBER_ID, TODAY, TODAY.minusDays(1)))
                    .hasFieldOrPropertyWithValue("errorCode", com.Hamalog.exception.ErrorCode.INVALID_QUERY_RANGE);
            assertThatThrownBy(() -> medicationStatsService.getAdherence(MEMBER_ID, TODAY.minusDays(366), TODAY))
                    .hasFieldOrPropertyWithValue("errorCode", com.Hamalog.exception.ErrorCode.INVALID_QUERY_RANGE);
            assertThatThrownBy(() -> medicationStatsService.getAdherence(MEMBER_ID, LocalDate.of(1, 1, 1), TODAY))
                    .hasFieldOrPropertyWithValue("errorCode", com.Hamalog.exception.ErrorCode.INVALID_QUERY_RANGE);
            org.mockito.Mockito.verifyNoInteractions(memberRepository, medicationRecordRepository);
        }

        @Test
        @DisplayName("실패: 존재하지 않는 회원")
        void fail_memberNotFound() {
            when(memberRepository.existsById(999L)).thenReturn(false);

            assertThatThrownBy(() -> medicationStatsService.getAdherence(
                    999L, LocalDate.of(2025, 1, 1), LocalDate.of(2025, 1, 7)))
                    .isInstanceOf(MemberNotFoundException.class);
        }
    }

    @Nested
    @DisplayName("복약 현황 요약 조회")
    class GetSummary {

        @Test
        @DisplayName("성공: 오늘 전체 회차·복용 수, 주간·월간·스케줄별 이행률은 시간이 지난 회차 기준")
        void success() {
            // given: 위와 같은 기록 (11-27 SKIPPED 1, 11-28 MISSED 1, 오늘 09:00 복용)
            LocalDate d1 = TODAY.minusDays(2);
            LocalDate d2 = TODAY.minusDays(1);
            when(memberRepository.existsById(MEMBER_ID)).thenReturn(true);
            when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID)).thenReturn(List.of(schedule));
            when(medicationRecordRepository.findByMemberIdAndScheduledDateBetween(MEMBER_ID, d1, TODAY))
                    .thenReturn(List.of(
                            record(1L, schedule, morning, d1, true, d1.atTime(9, 5)),
                            record(2L, schedule, evening, d1, false, null),
                            record(3L, schedule, morning, d2, true, d2.atTime(9, 0)),
                            record(4L, schedule, morning, TODAY, true, TODAY.atTime(9, 30))));

            // when
            MedicationSummaryResponse result = medicationStatsService.getSummary(MEMBER_ID);

            // then
            assertThat(result.totalActiveSchedules()).isEqualTo(1);
            // 오늘: 2회 중 1회 복용 (20:00 은 아직이라 이행률 분모에서 제외)
            assertThat(result.todayScheduled()).isEqualTo(2);
            assertThat(result.todayTaken()).isEqualTo(1);
            assertThat(result.todayAdherenceRate()).isEqualTo(100.0);
            // 주간·월간: 시간이 지난 5회차 중 3회 복용
            assertThat(result.weeklyAdherenceRate()).isEqualTo(60.0);
            assertThat(result.monthlyAdherenceRate()).isEqualTo(60.0);

            assertThat(result.scheduleSummaries()).singleElement().satisfies(summary -> {
                assertThat(summary.scheduleId()).isEqualTo(101L);
                assertThat(summary.medicationName()).isEqualTo("혈압약");
                assertThat(summary.totalRecords()).isEqualTo(5);
                assertThat(summary.takenCount()).isEqualTo(3);
                assertThat(summary.adherenceRate()).isEqualTo(60.0);
            });
        }

        @Test
        @DisplayName("성공: 아직 시작하지 않은 스케줄은 지금 먹는 약이 아니라 스케줄 수·요약에서 빠진다 (리포트와 같은 기준)")
        void success_futureSchedule() {
            // given
            MedicationSchedule future = schedule(102L, member(MEMBER_ID), "항생제", TODAY.plusDays(1), 5);
            time(future, 21L, LocalTime.of(8, 0));
            when(memberRepository.existsById(MEMBER_ID)).thenReturn(true);
            when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID)).thenReturn(List.of(future));

            // when
            MedicationSummaryResponse result = medicationStatsService.getSummary(MEMBER_ID);

            // then
            assertThat(result.totalActiveSchedules()).isZero();
            assertThat(result.todayScheduled()).isZero();
            assertThat(result.weeklyAdherenceRate()).isEqualTo(0.0);
            assertThat(result.scheduleSummaries()).isEmpty();
        }

        @Test
        @DisplayName("성공: 복용을 끝낸 약은 스케줄 수·스케줄별 요약에서 빠지고, 끝내기 전 회차는 오늘·주간 집계에 남는다")
        void success_finishedScheduleExcludedFromCountButKeptInTallies() {
            LocalDate yesterday = TODAY.minusDays(1);
            MedicationSchedule finished = schedule(104L, member(MEMBER_ID), "항생제", TODAY.minusDays(2), 7);
            MedicationTime finishedMorning = time(finished, 41L, LocalTime.of(8, 0));
            finished.finish(TODAY.atTime(10, 0));
            when(memberRepository.existsById(MEMBER_ID)).thenReturn(true);
            when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID))
                    .thenReturn(List.of(schedule, finished));
            when(medicationRecordRepository.findByMemberIdAndScheduledDateBetween(MEMBER_ID, TODAY.minusDays(2), TODAY))
                    .thenReturn(List.of(record(5L, finished, finishedMorning, yesterday, true, yesterday.atTime(8, 0))));

            MedicationSummaryResponse result = medicationStatsService.getSummary(MEMBER_ID);

            assertThat(result.totalActiveSchedules()).isEqualTo(1);
            assertThat(result.scheduleSummaries()).extracting(ScheduleSummary::scheduleId).containsExactly(101L);
            // 오늘: 혈압약 2회 + 끝낸 약의 08:00(끝내기 10:00 전) 1회
            assertThat(result.todayScheduled()).isEqualTo(3);
            // 주간: 혈압약 지난 5회(기록 없음) + 끝낸 약 지난 3회 중 1회 복용
            assertThat(result.weeklyAdherenceRate()).isEqualTo(12.5);
        }

        @Test
        @DisplayName("성공: 아주 오래전에 시작한 스케줄도 최근 366일만 펼친다 (DoS 방지)")
        void success_oldScheduleIsBoundedTo366Days() {
            MedicationSchedule ancient = schedule(103L, member(MEMBER_ID), "오래된 약", LocalDate.of(1, 1, 1), 1_000_000);
            time(ancient, 31L, LocalTime.of(8, 0));
            when(memberRepository.existsById(MEMBER_ID)).thenReturn(true);
            when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID)).thenReturn(List.of(ancient));

            MedicationSummaryResponse result = medicationStatsService.getSummary(MEMBER_ID);

            org.mockito.Mockito.verify(medicationRecordRepository)
                    .findByMemberIdAndScheduledDateBetween(MEMBER_ID, TODAY.minusDays(365), TODAY);
            assertThat(result.scheduleSummaries()).extracting(ScheduleSummary::totalRecords).containsExactly(366L);
        }

        @Test
        @DisplayName("성공: 활성 스케줄이 없는 경우")
        void success_noSchedules() {
            when(memberRepository.existsById(MEMBER_ID)).thenReturn(true);
            when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID)).thenReturn(List.of());

            MedicationSummaryResponse result = medicationStatsService.getSummary(MEMBER_ID);

            assertThat(result.totalActiveSchedules()).isZero();
            assertThat(result.scheduleSummaries()).isEmpty();
            assertThat(result.todayAdherenceRate()).isEqualTo(0.0);
        }

        @Test
        @DisplayName("실패: 존재하지 않는 회원")
        void fail_memberNotFound() {
            when(memberRepository.existsById(999L)).thenReturn(false);

            assertThatThrownBy(() -> medicationStatsService.getSummary(999L))
                    .isInstanceOf(MemberNotFoundException.class);
        }
    }
}
