package com.Hamalog.service.medication;

import static com.Hamalog.service.medication.MedicationDoseFixtures.clockAt;
import static com.Hamalog.service.medication.MedicationDoseFixtures.member;
import static com.Hamalog.service.medication.MedicationDoseFixtures.record;
import static com.Hamalog.service.medication.MedicationDoseFixtures.schedule;
import static com.Hamalog.service.medication.MedicationDoseFixtures.time;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.DoseSlot;
import com.Hamalog.domain.medication.DoseStatus;
import com.Hamalog.domain.medication.MedicationGroupColor;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.medication.projection.RecordedDoseProjection;
import com.Hamalog.dto.medication.projection.ScheduleGroupProjection;
import com.Hamalog.dto.medication.response.DailyDoseResponse;
import com.Hamalog.dto.medication.response.DoseGroupResponse;
import com.Hamalog.dto.medication.response.DoseResponse;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("하루 복용 회차 조회 서비스 테스트")
class MedicationDoseQueryServiceTest {

    private static final Long MEMBER_ID = 1L;
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);

    @Mock
    private MedicationScheduleRepository medicationScheduleRepository;

    @Mock
    private MedicationRecordRepository medicationRecordRepository;

    /** 그룹 정보 (기본: 그룹 없음) */
    @Mock
    private MedicationScheduleGroupService medicationScheduleGroupService;

    private Member member;
    private MedicationSchedule bloodPressure;
    private MedicationTime bpMorning;
    private MedicationTime bpEvening;
    private MedicationTime bpLateNight;
    private MedicationSchedule vitamin;
    private MedicationTime vitaminMorning;

    @BeforeEach
    void setUp() {
        member = member(MEMBER_ID);
        bloodPressure = schedule(101L, member, "혈압약", TODAY.minusDays(3), 14);
        bpMorning = time(bloodPressure, 11L, LocalTime.of(9, 0));
        bpEvening = time(bloodPressure, 12L, LocalTime.of(19, 0));
        bpLateNight = time(bloodPressure, 13L, LocalTime.of(1, 0));
        vitamin = schedule(102L, member, "비타민", TODAY.minusDays(10), 90);
        vitaminMorning = time(vitamin, 21L, LocalTime.of(9, 0));
    }

    private MedicationDoseQueryService serviceAt(LocalDateTime now) {
        MedicationDoseReader reader = new MedicationDoseReader(
                medicationScheduleRepository, medicationRecordRepository, DosePolicy.defaultPolicy());
        return new MedicationDoseQueryService(reader, medicationScheduleGroupService, clockAt(now));
    }

    private List<DoseResponse> slot(DailyDoseResponse response, DoseSlot slot) {
        return response.slots().stream().filter(s -> s.slot() == slot).findFirst().orElseThrow().doses();
    }

    @Nested
    @DisplayName("하루 회차 조회")
    class GetDailyDoses {

        @Test
        @DisplayName("성공: 상태 계산, 시간대 묶음, 요약(분모에서 UPCOMING·DUE 제외)")
        void success_statusesAndSummary() {
            // given: 오늘 12:00 - 혈압약 09:00 늦게 복용, 비타민 09:00 기록 없음(MISSED),
            //        혈압약 19:00 UPCOMING, 혈압약 01:00(다음날 새벽) UPCOMING
            when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID))
                    .thenReturn(List.of(bloodPressure, vitamin));
            when(medicationRecordRepository.findByMemberIdAndScheduledDateBetween(MEMBER_ID, TODAY, TODAY))
                    .thenReturn(List.of(record(503L, bloodPressure, bpMorning, TODAY, true, TODAY.atTime(11, 10))));
            // 복용 완료 기록 12건 (시작일~오늘 × 3시각) + 복약 시작 전 날짜 기록 1건(회차가 없어 세지 않음)
            List<RecordedDoseProjection> taken = new java.util.ArrayList<>();
            for (int day = 0; day <= 3; day++) {
                for (long timeId : new long[] {11L, 12L, 13L}) {
                    taken.add(new RecordedDoseProjection(101L, timeId, TODAY.minusDays(day), true));
                }
            }
            taken.add(new RecordedDoseProjection(101L, 11L, TODAY.minusDays(4), true));
            when(medicationRecordRepository.findRecordedDosesByScheduleIds(anyCollection())).thenReturn(taken);

            // when
            DailyDoseResponse response = serviceAt(TODAY.atTime(12, 0)).getDailyDoses(MEMBER_ID, TODAY);

            // then
            assertThat(response.date()).isEqualTo(TODAY);
            assertThat(response.summary().scheduled()).isEqualTo(4);
            assertThat(response.summary().taken()).isEqualTo(1);
            assertThat(response.summary().skipped()).isZero();
            assertThat(response.summary().missed()).isEqualTo(1);
            assertThat(response.summary().rate()).isEqualTo(50.0);

            assertThat(response.slots()).extracting(DailyDoseResponse.SlotDoses::slot)
                    .containsExactly(DoseSlot.MORNING, DoseSlot.LUNCH, DoseSlot.EVENING);

            // 같은 09:00 이면 약 이름 순 (비타민 < 혈압약)
            List<DoseResponse> morning = slot(response, DoseSlot.MORNING);
            assertThat(morning).extracting(DoseResponse::name).containsExactly("비타민", "혈압약");
            assertThat(morning).extracting(DoseResponse::status)
                    .containsExactly(DoseStatus.MISSED, DoseStatus.TAKEN_LATE);
            DoseResponse bpDose = morning.get(1);
            assertThat(bpDose.recordId()).isEqualTo(503L);
            assertThat(bpDose.takenAt()).isEqualTo(TODAY.atTime(11, 10));
            assertThat(bpDose.plannedAt()).isEqualTo(TODAY.atTime(9, 0));
            assertThat(bpDose.takenCount()).isEqualTo(12L);
            assertThat(bpDose.totalCount()).isEqualTo(14 * 3);
            assertThat(morning.get(0).takenCount()).isZero();

            // 회차 없는 시간대는 빈 배열
            assertThat(slot(response, DoseSlot.LUNCH)).isEmpty();

            // 저녁: 19:00 → 다음날 01:00 순
            List<DoseResponse> evening = slot(response, DoseSlot.EVENING);
            assertThat(evening).extracting(DoseResponse::timeId).containsExactly(12L, 13L);
            assertThat(evening.get(1).plannedAt()).isEqualTo(TODAY.plusDays(1).atTime(1, 0));
            assertThat(evening).extracting(DoseResponse::status).containsOnly(DoseStatus.UPCOMING);
        }

        @Test
        @DisplayName("성공: 회차마다 약의 복약 그룹(색 점·이름)을 붙인다 — 그룹 조회는 한 번, 그룹 없는 약은 null")
        void success_groupOnEachDose() {
            when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID))
                    .thenReturn(List.of(bloodPressure, vitamin));
            when(medicationRecordRepository.findByMemberIdAndScheduledDateBetween(MEMBER_ID, TODAY, TODAY))
                    .thenReturn(List.of());
            when(medicationRecordRepository.findRecordedDosesByScheduleIds(anyCollection())).thenReturn(List.of());
            when(medicationScheduleGroupService.findGroupsBySchedules(anyCollection())).thenReturn(Map.of(
                    102L, new ScheduleGroupProjection(102L, 7L, "영양제", MedicationGroupColor.GREEN)));

            DailyDoseResponse response = serviceAt(TODAY.atTime(12, 0)).getDailyDoses(MEMBER_ID, TODAY);

            List<DoseResponse> morning = slot(response, DoseSlot.MORNING);
            assertThat(morning).extracting(DoseResponse::name).containsExactly("비타민", "혈압약");
            assertThat(morning.get(0).group()).isEqualTo(new DoseGroupResponse(7L, "영양제", MedicationGroupColor.GREEN));
            assertThat(morning.get(1).group()).isNull();
            assertThat(slot(response, DoseSlot.EVENING)).extracting(DoseResponse::group).containsOnlyNulls();
            verify(medicationScheduleGroupService, times(1)).findGroupsBySchedules(anyCollection());
        }

        @Test
        @DisplayName("성공: date 생략 시 새벽 04:00 전에는 전날 회차를 보여준다")
        void success_defaultDateBeforeDayStart() {
            // given: 11-30 02:00 → 논리적 오늘은 11-29
            when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID))
                    .thenReturn(List.of(bloodPressure));
            when(medicationRecordRepository.findByMemberIdAndScheduledDateBetween(MEMBER_ID, TODAY, TODAY))
                    .thenReturn(List.of());

            // when
            DailyDoseResponse response = serviceAt(TODAY.plusDays(1).atTime(2, 0)).getDailyDoses(MEMBER_ID, null);

            // then: 01:00 회차(11-30 01:00)는 아직 +2h 안이라 DUE
            assertThat(response.date()).isEqualTo(TODAY);
            assertThat(slot(response, DoseSlot.EVENING)).extracting(DoseResponse::timeId, DoseResponse::status)
                    .containsExactly(
                            org.assertj.core.groups.Tuple.tuple(12L, DoseStatus.MISSED),
                            org.assertj.core.groups.Tuple.tuple(13L, DoseStatus.DUE));
        }

        @Test
        @DisplayName("성공: 비활성 스케줄과 복약 기간 밖 날짜는 제외")
        void success_excludesInactiveAndOutOfPeriod() {
            // given: 혈압약은 비활성, 비타민은 기간 안
            // 끝낸 시각을 모르는 예전 비활성 스케줄 (복용 끝내기 이력은 MedicationDoseReaderLifecycleTest)
            org.springframework.test.util.ReflectionTestUtils.setField(bloodPressure, "isActive", false);
            LocalDate beforeVitamin = TODAY.minusDays(11);
            when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID))
                    .thenReturn(List.of(bloodPressure, vitamin));
            when(medicationRecordRepository.findByMemberIdAndScheduledDateBetween(eq(MEMBER_ID), any(), any()))
                    .thenReturn(List.of());

            // when
            DailyDoseResponse today = serviceAt(TODAY.atTime(12, 0)).getDailyDoses(MEMBER_ID, TODAY);
            DailyDoseResponse before = serviceAt(TODAY.atTime(12, 0)).getDailyDoses(MEMBER_ID, beforeVitamin);

            // then
            assertThat(today.slots()).flatExtracting(DailyDoseResponse.SlotDoses::doses)
                    .extracting(DoseResponse::scheduleId).containsOnly(102L);
            assertThat(before.summary().scheduled()).isZero();
            assertThat(before.summary().rate()).isEqualTo(0.0);
        }

        @Test
        @DisplayName("성공: 삭제된 복용 시각은 삭제 전 회차만 보인다")
        void success_deletedTimeKeepsPastDoses() {
            // given: 19:00 시각을 오늘 15:00 에 삭제 → 어제 19:00 회차는 보이고 오늘 19:00 회차는 없음
            bpEvening.delete(TODAY.atTime(15, 0));
            LocalDate yesterday = TODAY.minusDays(1);
            when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID))
                    .thenReturn(List.of(bloodPressure));
            when(medicationRecordRepository.findByMemberIdAndScheduledDateBetween(eq(MEMBER_ID), any(), any()))
                    .thenReturn(List.of(record(700L, bloodPressure, bpEvening, yesterday, true, yesterday.atTime(19, 5))));
            when(medicationRecordRepository.findRecordedDosesByScheduleIds(anyCollection())).thenReturn(List.of());

            // when
            MedicationDoseQueryService service = serviceAt(TODAY.atTime(16, 0));
            DailyDoseResponse yesterdayResponse = service.getDailyDoses(MEMBER_ID, yesterday);
            DailyDoseResponse todayResponse = service.getDailyDoses(MEMBER_ID, TODAY);

            // then
            assertThat(slot(yesterdayResponse, DoseSlot.EVENING)).extracting(DoseResponse::timeId, DoseResponse::status)
                    .contains(org.assertj.core.groups.Tuple.tuple(12L, DoseStatus.TAKEN));
            assertThat(slot(todayResponse, DoseSlot.EVENING)).extracting(DoseResponse::timeId)
                    .doesNotContain(12L);
        }

        @Test
        @DisplayName("성공: 활성 스케줄이 없으면 기록을 조회하지 않고 빈 시간대 3개")
        void success_noSchedules() {
            // given
            when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID)).thenReturn(List.of());

            // when
            DailyDoseResponse response = serviceAt(TODAY.atTime(12, 0)).getDailyDoses(MEMBER_ID, TODAY);

            // then
            assertThat(response.slots()).hasSize(3).allMatch(s -> s.doses().isEmpty());
            assertThat(response.summary().scheduled()).isZero();
            verify(medicationRecordRepository, org.mockito.Mockito.never())
                    .findByMemberIdAndScheduledDateBetween(any(), any(), any());
        }
    }
}
