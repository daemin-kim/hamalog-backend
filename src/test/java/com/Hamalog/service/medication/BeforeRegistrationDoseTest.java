package com.Hamalog.service.medication;

import static com.Hamalog.service.medication.MedicationDoseFixtures.clockAt;
import static com.Hamalog.service.medication.MedicationDoseFixtures.member;
import static com.Hamalog.service.medication.MedicationDoseFixtures.record;
import static com.Hamalog.service.medication.MedicationDoseFixtures.schedule;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.DoseStatus;
import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.domain.medication.ScheduleDoseProgress;
import com.Hamalog.dto.medication.projection.RecordedDoseProjection;
import com.Hamalog.dto.medication.response.DailyDoseResponse;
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
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 등록 전 회차 (UX D44, gaps G24) - 스케줄·복용 시각을 등록하기 전에 예정된 회차는 기록이 없으면 BEFORE_REGISTRATION.
 * 놓침이 아니고, 기록하지 않으면 전체 회차·이행률·놓침에서 빠진다. 기록하면 평소 상태로 센다.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("등록 전 회차 (D44 BEFORE_REGISTRATION)")
class BeforeRegistrationDoseTest {

    private static final Long MEMBER_ID = 1L;
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
    /** 밤 21:20 에 등록 */
    private static final LocalDateTime REGISTERED_AT = TODAY.atTime(21, 20);
    private static final LocalDateTime NOW = TODAY.atTime(21, 30);

    @Mock
    private MedicationScheduleRepository medicationScheduleRepository;

    @Mock
    private MedicationRecordRepository medicationRecordRepository;

    @Mock
    private MedicationScheduleGroupService medicationScheduleGroupService;

    private MedicationSchedule schedule;
    private MedicationTime nine;
    private MedicationTime thirteen;
    private MedicationTime twentyTwo;

    @BeforeEach
    void setUp() {
        schedule = schedule(101L, member(MEMBER_ID), "항우울제", TODAY, 7);
        schedule.registerAt(REGISTERED_AT);
        nine = time(11L, LocalTime.of(9, 0));
        thirteen = time(12L, LocalTime.of(13, 0));
        twentyTwo = time(13L, LocalTime.of(22, 0));
    }

    private MedicationTime time(Long id, LocalTime takeTime) {
        MedicationTime time = new MedicationTime(schedule, takeTime, TODAY, REGISTERED_AT.plusSeconds(3));
        ReflectionTestUtils.setField(time, "medicationTimeId", id);
        schedule.getMedicationTimes().add(time);
        return time;
    }

    private DailyDoseResponse daily(List<MedicationRecord> records) {
        when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID)).thenReturn(List.of(schedule));
        when(medicationRecordRepository.findByMemberIdAndScheduledDateBetween(MEMBER_ID, TODAY, TODAY)).thenReturn(records);
        when(medicationRecordRepository.findRecordedDosesByScheduleIds(anyCollection())).thenReturn(records.stream()
                .map(r -> new RecordedDoseProjection(101L, r.getMedicationTime().getMedicationTimeId(),
                        r.getScheduledDate(), r.getIsTakeMedication()))
                .toList());
        when(medicationScheduleGroupService.findGroupsBySchedules(anyCollection())).thenReturn(Map.of());
        MedicationDoseReader reader = new MedicationDoseReader(
                medicationScheduleRepository, medicationRecordRepository, DosePolicy.defaultPolicy());
        return new MedicationDoseQueryService(reader, medicationScheduleGroupService, clockAt(NOW))
                .getDailyDoses(MEMBER_ID, TODAY);
    }

    private List<DoseResponse> doses(DailyDoseResponse response) {
        return response.slots().stream().flatMap(slot -> slot.doses().stream()).toList();
    }

    @Nested
    @DisplayName("밤 21:20 에 등록한 날")
    class RegisteredAtNight {

        @Test
        @DisplayName("09:00·13:00 은 BEFORE_REGISTRATION (놓침 아님), 분모·놓침에서 빠지고 순번·전체 회차에는 들어간다 (D22)")
        void beforeRegistrationExcluded() {
            DailyDoseResponse response = daily(List.of());

            assertThat(doses(response)).extracting(DoseResponse::timeId, DoseResponse::status).containsExactly(
                    org.assertj.core.groups.Tuple.tuple(11L, DoseStatus.BEFORE_REGISTRATION),
                    org.assertj.core.groups.Tuple.tuple(12L, DoseStatus.BEFORE_REGISTRATION),
                    org.assertj.core.groups.Tuple.tuple(13L, DoseStatus.UPCOMING));
            assertThat(response.summary().scheduled()).isEqualTo(1);
            assertThat(response.summary().missed()).isZero();
            assertThat(response.summary().beforeRegistration()).isEqualTo(2);
            assertThat(response.summary().rate()).isEqualTo(0.0);
            // '(n/전체)' 는 기록 여부와 무관 (D22): 7일 × 3회, 순번은 09:00·13:00·22:00 = 1·2·3 (QA-025·026)
            assertThat(doses(response)).allSatisfy(dose -> assertThat(dose.totalCount()).isEqualTo(21));
            assertThat(doses(response)).extracting(DoseResponse::doseIndex).containsExactly(1, 2, 3);
        }

        @Test
        @DisplayName("등록 전 회차도 기록할 수 있고, 기록하면 평소처럼 센다 (상태·분모·누적 복용, 전체 회차는 그대로)")
        void recordedBeforeRegistrationCounts() {
            MedicationRecord taken = record(501L, schedule, nine, TODAY, true, NOW);

            DailyDoseResponse response = daily(List.of(taken));

            DoseResponse nineDose = doses(response).get(0);
            assertThat(nineDose.status()).isEqualTo(DoseStatus.TAKEN_LATE);
            assertThat(nineDose.takenCount()).isEqualTo(1);
            assertThat(nineDose.totalCount()).isEqualTo(21);
            assertThat(nineDose.doseIndex()).isEqualTo(1);
            assertThat(response.summary().scheduled()).isEqualTo(2);
            assertThat(response.summary().taken()).isEqualTo(1);
            assertThat(response.summary().beforeRegistration()).isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("규칙")
    class Rules {

        @Test
        @DisplayName("시작일을 과거로 잡으면 지난 회차도 등록 전 회차 (소급 기록용)")
        void pastStartDate() {
            MedicationSchedule past = schedule(102L, member(MEMBER_ID), "비타민", TODAY.minusDays(3), 10);
            past.registerAt(TODAY.atTime(12, 0));
            MedicationTime morning = new MedicationTime(past, LocalTime.of(8, 0), null, TODAY.atTime(12, 0));
            past.getMedicationTimes().add(morning);

            assertThat(past.isBeforeRegistration(morning, TODAY.minusDays(3))).isTrue();
            assertThat(past.isBeforeRegistration(morning, TODAY)).isTrue();
            assertThat(past.isBeforeRegistration(morning, TODAY.plusDays(1))).isFalse();
            // 전체 회차는 기록·등록 시각과 무관하게 10일 × 1회 (D22), 시각을 찾을 수 없는 기록은 누적 복용에서 무시
            assertThat(ScheduleDoseProgress.of(past, List.of()).totalCount()).isEqualTo(10);
            assertThat(ScheduleDoseProgress.of(past, List.of(
                    new ScheduleDoseProgress.RecordedDose(null, TODAY.minusDays(1), true))).takenCount())
                    .as("시각을 찾을 수 없는 기록은 무시").isZero();
        }

        @Test
        @DisplayName("나중에 추가한 시각은 그 시각이 생긴 순간 전 회차가 등록 전 회차")
        void addedTimeUsesItsCreatedAt() {
            MedicationSchedule old = schedule(103L, member(MEMBER_ID), "혈압약", TODAY.minusDays(10), 30);
            old.registerAt(TODAY.minusDays(11).atTime(9, 0));
            MedicationTime added = new MedicationTime(old, LocalTime.of(10, 0), TODAY, TODAY.atTime(15, 0));
            old.getMedicationTimes().add(added);

            assertThat(old.registeredAt(added)).isEqualTo(TODAY.atTime(15, 0));
            assertThat(old.isBeforeRegistration(added, TODAY)).isTrue();
            assertThat(old.isBeforeRegistration(added, TODAY.plusDays(1))).isFalse();
        }

        @Test
        @DisplayName("등록 시각을 모르는 예전 데이터(created_at 없음)는 등록 전 회차가 없다 - 적용일 규칙만")
        void unknownRegistration() {
            MedicationSchedule legacy = schedule(104L, member(MEMBER_ID), "예전약", TODAY.minusDays(3), 7);
            MedicationTime morning = legacy.addMedicationTime(LocalTime.of(8, 0));

            assertThat(legacy.registeredAt(morning)).isNull();
            assertThat(legacy.isBeforeRegistration(morning, TODAY.minusDays(3))).isFalse();
            assertThat(DosePolicy.defaultPolicy().resolveStatus(
                    TODAY.minusDays(3).atTime(8, 0), null, NOW, null)).isEqualTo(DoseStatus.MISSED);
        }

        @Test
        @DisplayName("홈 캘린더: 등록 전 회차만 있는 날은 복용률 없음(null)")
        void calendarRateNullWhenOnlyBeforeRegistration() {
            MedicationDoseReader reader = new MedicationDoseReader(
                    medicationScheduleRepository, medicationRecordRepository, DosePolicy.defaultPolicy());
            var doses = reader.expand(List.of(schedule), List.of(), TODAY, TODAY, TODAY.atTime(21, 25));
            List<com.Hamalog.domain.medication.MedicationDose> onlyBefore = doses.stream()
                    .filter(com.Hamalog.domain.medication.MedicationDose::isBeforeRegistration).toList();

            assertThat(onlyBefore).hasSize(2);
            assertThat(com.Hamalog.service.home.HomeCalendarServiceTestAccess.doseRate(onlyBefore)).isNull();
        }
    }
}
