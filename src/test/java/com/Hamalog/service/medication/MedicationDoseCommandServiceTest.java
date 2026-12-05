package com.Hamalog.service.medication;

import static com.Hamalog.service.medication.MedicationDoseFixtures.clockAt;
import static com.Hamalog.service.medication.MedicationDoseFixtures.member;
import static com.Hamalog.service.medication.MedicationDoseFixtures.record;
import static com.Hamalog.service.medication.MedicationDoseFixtures.schedule;
import static com.Hamalog.service.medication.MedicationDoseFixtures.time;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.hama.MissionCode;
import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.DoseStatus;
import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.dto.hama.response.MissionRewardResponse;
import com.Hamalog.dto.medication.request.DoseBatchRequest;
import com.Hamalog.dto.medication.request.DoseRecordRequest;
import com.Hamalog.dto.medication.response.DailyDoseResponse;
import com.Hamalog.dto.medication.response.DoseResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.medication.MedicationScheduleNotFoundException;
import com.Hamalog.exception.medication.MedicationTimeNotFoundException;
import com.Hamalog.exception.validation.InvalidInputException;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.service.hama.MissionRewardService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("복용 회차 기록 서비스 테스트")
class MedicationDoseCommandServiceTest {

    private static final Long MEMBER_ID = 1L;
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
    private static final LocalDateTime NOW = TODAY.atTime(12, 0);

    @Mock
    private MedicationScheduleRepository medicationScheduleRepository;

    @Mock
    private MedicationRecordRepository medicationRecordRepository;

    @Mock
    private MedicationDoseQueryService medicationDoseQueryService;

    @Mock
    private MissionRewardService missionRewardService;

    @Mock
    private MedicationScheduleGroupService medicationScheduleGroupService;

    private MedicationDoseCommandService service;
    private MedicationSchedule schedule;
    private MedicationTime morning;
    private MedicationTime evening;

    @BeforeEach
    void setUp() {
        schedule = schedule(101L, member(MEMBER_ID), "혈압약", TODAY.minusDays(20), 30);
        morning = time(schedule, 11L, LocalTime.of(9, 0));
        evening = time(schedule, 12L, LocalTime.of(19, 0));

        MedicationDoseReader reader = new MedicationDoseReader(
                medicationScheduleRepository, medicationRecordRepository, DosePolicy.defaultPolicy());
        service = new MedicationDoseCommandService(
                medicationScheduleRepository,
                medicationRecordRepository,
                reader,
                medicationDoseQueryService,
                DosePolicy.defaultPolicy(),
                missionRewardService,
                medicationScheduleGroupService,
                clockAt(NOW)
        );

        lenient().when(medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(101L, MEMBER_ID)).thenReturn(Optional.of(schedule));
        lenient().when(medicationRecordRepository.save(any(MedicationRecord.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(medicationRecordRepository.findRecordedDosesByScheduleIds(anyCollection())).thenReturn(List.of());
        lenient().when(medicationDoseQueryService.getDailyDoses(eq(MEMBER_ID), any()))
                .thenAnswer(invocation -> new DailyDoseResponse(invocation.getArgument(1), null, List.of(), null));
    }

    private DoseRecordRequest taken(LocalDateTime takenAt) {
        return new DoseRecordRequest(DoseRecordRequest.Status.TAKEN, takenAt);
    }

    @Nested
    @DisplayName("회차 기록 (upsert)")
    class RecordDose {

        @Test
        @DisplayName("성공: 기록이 없으면 생성하고 takenAt 생략 시 현재 시각")
        void success_createWithNow() {
            // given
            when(medicationRecordRepository.findDoseRecordForUpdate(11L, TODAY))
                    .thenReturn(Optional.empty());

            // when
            DoseResponse response = service.recordDose(MEMBER_ID, 101L, 11L, TODAY, taken(null));

            // then
            ArgumentCaptor<MedicationRecord> saved = ArgumentCaptor.forClass(MedicationRecord.class);
            verify(medicationRecordRepository).save(saved.capture());
            assertThat(saved.getValue().getScheduledDate()).isEqualTo(TODAY);
            assertThat(saved.getValue().getIsTakeMedication()).isTrue();
            assertThat(saved.getValue().getRealTakeTime()).isEqualTo(NOW);

            // 09:00 예정, 12:00 복용 → +2h 초과라 TAKEN_LATE
            assertThat(response.status()).isEqualTo(DoseStatus.TAKEN_LATE);
            assertThat(response.takenAt()).isEqualTo(NOW);
            assertThat(response.plannedAt()).isEqualTo(TODAY.atTime(9, 0));
            assertThat(response.totalCount()).isEqualTo(60);
        }

        @Test
        @DisplayName("성공: 같은 회차를 다시 기록하면 새로 만들지 않고 덮어쓴다")
        void success_updateExisting() {
            // given
            MedicationRecord existing = record(503L, schedule, morning, TODAY, false, null);
            when(medicationRecordRepository.findDoseRecordForUpdate(11L, TODAY))
                    .thenReturn(Optional.of(existing));

            // when
            DoseResponse response = service.recordDose(MEMBER_ID, 101L, 11L, TODAY, taken(TODAY.atTime(9, 10)));

            // then
            verify(medicationRecordRepository, never()).save(any());
            assertThat(existing.getIsTakeMedication()).isTrue();
            assertThat(existing.getRealTakeTime()).isEqualTo(TODAY.atTime(9, 10));
            assertThat(response.recordId()).isEqualTo(503L);
            assertThat(response.status()).isEqualTo(DoseStatus.TAKEN);
        }

        @Test
        @DisplayName("성공: SKIPPED 는 takenAt 을 무시하고 비운다")
        void success_skipped() {
            // given
            MedicationRecord existing = record(503L, schedule, morning, TODAY, true, TODAY.atTime(9, 5));
            when(medicationRecordRepository.findDoseRecordForUpdate(11L, TODAY))
                    .thenReturn(Optional.of(existing));

            // when
            DoseResponse response = service.recordDose(MEMBER_ID, 101L, 11L, TODAY,
                    new DoseRecordRequest(DoseRecordRequest.Status.SKIPPED, TODAY.atTime(9, 5)));

            // then
            assertThat(existing.getIsTakeMedication()).isFalse();
            assertThat(existing.getRealTakeTime()).isNull();
            assertThat(response.status()).isEqualTo(DoseStatus.SKIPPED);
            assertThat(response.takenAt()).isNull();
        }

        @Test
        @DisplayName("성공: 예정 시각 전인 오늘 회차도 미리 기록할 수 있다")
        void success_upcomingDoseToday() {
            // given
            when(medicationRecordRepository.findDoseRecordForUpdate(12L, TODAY))
                    .thenReturn(Optional.empty());

            // when
            DoseResponse response = service.recordDose(MEMBER_ID, 101L, 12L, TODAY, taken(null));

            // then
            assertThat(response.status()).isEqualTo(DoseStatus.TAKEN);
            assertThat(response.plannedAt()).isEqualTo(TODAY.atTime(19, 0));
        }

        @Test
        @DisplayName("경계: 오늘 포함 7일(오늘−6일)까지 소급 기록 가능, 오늘−7일은 INVALID_DOSE_DATE (UX D8, QA-021)")
        void success_backfillSevenDaysIncludingToday() {
            // given
            LocalDate sixDaysAgo = TODAY.minusDays(6);
            when(medicationRecordRepository.findDoseRecordForUpdate(11L, sixDaysAgo))
                    .thenReturn(Optional.empty());

            // when
            DoseResponse response = service.recordDose(
                    MEMBER_ID, 101L, 11L, sixDaysAgo, taken(sixDaysAgo.atTime(9, 0)));

            // then
            assertThat(response.status()).isEqualTo(DoseStatus.TAKEN);
            assertThatThrownBy(() -> service.recordDose(MEMBER_ID, 101L, 11L, TODAY.minusDays(7), taken(null)))
                    .isInstanceOf(InvalidInputException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_DOSE_DATE);
        }

        @Test
        @DisplayName("성공: 새벽 04:00 전에는 전날이 오늘이므로 전날 회차를 기록할 수 있다")
        void success_logicalTodayBeforeDayStart() {
            // given: 11-30 01:30 → 논리적 오늘 11-29, 11-30 회차는 아직 미래
            MedicationDoseCommandService lateNight = new MedicationDoseCommandService(
                    medicationScheduleRepository, medicationRecordRepository,
                    new MedicationDoseReader(medicationScheduleRepository, medicationRecordRepository,
                            DosePolicy.defaultPolicy()),
                    medicationDoseQueryService, DosePolicy.defaultPolicy(),
                    missionRewardService, medicationScheduleGroupService, clockAt(TODAY.plusDays(1).atTime(1, 30)));
            when(medicationRecordRepository.findDoseRecordForUpdate(12L, TODAY))
                    .thenReturn(Optional.empty());

            // when & then
            assertThat(lateNight.recordDose(MEMBER_ID, 101L, 12L, TODAY, taken(null)).status())
                    .isEqualTo(DoseStatus.TAKEN_LATE);
            assertThatThrownBy(() -> lateNight.recordDose(MEMBER_ID, 101L, 12L, TODAY.plusDays(1), taken(null)))
                    .isInstanceOf(InvalidInputException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_DOSE_DATE);
        }

        @Test
        @DisplayName("실패: 미래 날짜, 8일 전, 복약 기간 밖은 INVALID_DOSE_DATE")
        void fail_invalidDate() {
            MedicationSchedule recent = schedule(201L, schedule.getMember(), "항생제", TODAY.minusDays(2), 5);
            time(recent, 31L, LocalTime.of(8, 0));
            when(medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(201L, MEMBER_ID)).thenReturn(Optional.of(recent));

            assertThatThrownBy(() -> service.recordDose(MEMBER_ID, 101L, 11L, TODAY.plusDays(1), taken(null)))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_DOSE_DATE);
            assertThatThrownBy(() -> service.recordDose(MEMBER_ID, 101L, 11L, TODAY.minusDays(8), taken(null)))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_DOSE_DATE);
            assertThatThrownBy(() -> service.recordDose(MEMBER_ID, 201L, 31L, TODAY.minusDays(3), taken(null)))
                    .isInstanceOf(InvalidInputException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_DOSE_DATE);
            verify(medicationRecordRepository, never()).save(any());
        }

        @Test
        @DisplayName("실패: 미래 takenAt 은 INVALID_PARAMETER")
        void fail_futureTakenAt() {
            assertThatThrownBy(() -> service.recordDose(MEMBER_ID, 101L, 11L, TODAY, taken(NOW.plusMinutes(1))))
                    .isInstanceOf(InvalidInputException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_PARAMETER);
        }

        @Test
        @DisplayName("실패: 다른 회원의 스케줄은 없는 것과 같게 404")
        void fail_otherMember() {
            assertThatThrownBy(() -> service.recordDose(2L, 101L, 11L, TODAY, taken(null)))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.MEDICATION_SCHEDULE_NOT_FOUND);
            verify(medicationRecordRepository, never()).save(any());
        }

        @Test
        @DisplayName("실패: 스케줄 없음 404, 스케줄 소속이 아닌 복용 시각 404")
        void fail_notFound() {
            when(medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(999L, MEMBER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.recordDose(MEMBER_ID, 999L, 11L, TODAY, taken(null)))
                    .isInstanceOf(MedicationScheduleNotFoundException.class);
            assertThatThrownBy(() -> service.recordDose(MEMBER_ID, 101L, 99L, TODAY, taken(null)))
                    .isInstanceOf(MedicationTimeNotFoundException.class);
        }

        @Test
        @DisplayName("실패: 삭제된 복용 시각은 삭제 이후 회차를 기록할 수 없다 (삭제 전 회차는 가능)")
        void fail_deletedTime() {
            // given: 19:00 시각을 어제 20:00 에 삭제 → 어제 19:00 회차는 유효, 오늘 19:00 회차는 없음
            evening.delete(TODAY.minusDays(1).atTime(20, 0));
            when(medicationRecordRepository.findDoseRecordForUpdate(12L, TODAY.minusDays(1)))
                    .thenReturn(Optional.empty());

            // when & then
            assertThatThrownBy(() -> service.recordDose(MEMBER_ID, 101L, 12L, TODAY, taken(null)))
                    .isInstanceOf(MedicationTimeNotFoundException.class);
            assertThat(service.recordDose(MEMBER_ID, 101L, 12L, TODAY.minusDays(1), taken(null)).status())
                    .isEqualTo(DoseStatus.TAKEN_LATE);
        }

        @Test
        @DisplayName("실패: 끝낸 다음 날부터는 끝낸 뒤 회차가 INVALID_DOSE_DATE (끝내기 전 회차는 가능) - 기록 없는 회차의 취소도 같다")
        void fail_afterFinish() {
            // 어제 10:00 에 복용 끝 → 어제 09:00 회차는 유효, 19:00 회차는 없음
            LocalDate yesterday = TODAY.minusDays(1);
            schedule.finish(yesterday.atTime(10, 0));
            when(medicationRecordRepository.findDoseRecordForUpdate(11L, yesterday)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.recordDose(MEMBER_ID, 101L, 12L, yesterday, taken(null)))
                    .isInstanceOf(InvalidInputException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_DOSE_DATE);
            assertThatThrownBy(() -> service.cancelDose(MEMBER_ID, 101L, 12L, yesterday))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_DOSE_DATE);
            assertThat(service.recordDose(MEMBER_ID, 101L, 11L, yesterday, taken(null)).status())
                    .isEqualTo(DoseStatus.TAKEN_LATE);
        }

        @Test
        @DisplayName("성공: 끝낸 날에는 끝낸 뒤 회차도 기록을 받는다 (미리 기록한 회차를 취소한 뒤 되돌리기, R4-008)")
        void success_finishDayAcceptsLateDose() {
            schedule.finish(TODAY.atTime(10, 0));
            when(medicationRecordRepository.findDoseRecordForUpdate(12L, TODAY)).thenReturn(Optional.empty());

            assertThat(service.recordDose(MEMBER_ID, 101L, 12L, TODAY, taken(null)).status())
                    .isEqualTo(DoseStatus.TAKEN);
        }

        @Test
        @DisplayName("실패: 복용 중에 추가한 시각은 적용일 전 회차를 기록할 수 없다 (INVALID_DOSE_DATE)")
        void fail_beforeEffectiveFrom() {
            MedicationTime added = new MedicationTime(schedule, LocalTime.of(13, 0), TODAY);
            org.springframework.test.util.ReflectionTestUtils.setField(added, "medicationTimeId", 13L);
            schedule.getMedicationTimes().add(added);

            assertThatThrownBy(() -> service.recordDose(MEMBER_ID, 101L, 13L, TODAY.minusDays(1), taken(null)))
                    .isInstanceOf(InvalidInputException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_DOSE_DATE);
            verify(medicationRecordRepository, never()).save(any());
        }

        @Test
        @DisplayName("누적 복용 횟수는 회차가 있는 기록만 센다 (기간 밖 기록 제외, 끝내기 전에 미리 기록한 끝낸 뒤 회차는 포함 - R4-001)")
        void takenCountUsesDoseRule() {
            schedule.finish(TODAY.atTime(10, 0));
            when(medicationRecordRepository.findDoseRecordForUpdate(11L, TODAY)).thenReturn(Optional.empty());
            when(medicationRecordRepository.findRecordedDosesByScheduleIds(anyCollection())).thenReturn(List.of(
                    new com.Hamalog.dto.medication.projection.RecordedDoseProjection(101L, 11L, TODAY.minusDays(1), true),
                    new com.Hamalog.dto.medication.projection.RecordedDoseProjection(101L, 11L, TODAY, true),
                    // 끝내기 전에 미리 기록한 오늘 19:00 (끝낸 뒤 회차지만 기록이 있어 남는다 - R4-001)
                    new com.Hamalog.dto.medication.projection.RecordedDoseProjection(101L, 12L, TODAY, true),
                    // 기간 밖 (시작 전)
                    new com.Hamalog.dto.medication.projection.RecordedDoseProjection(101L, 11L, TODAY.minusDays(30), true)));

            var dose = service.recordDose(MEMBER_ID, 101L, 11L, TODAY, taken(null));

            assertThat(dose.takenCount()).isEqualTo(3);
            assertThat(dose.takenCount()).isLessThanOrEqualTo(dose.totalCount());
            // 시작 20일 전부터 오늘 아침까지: 하루 2회 × 20일 + 오늘 아침 1회 + 기록이 있는 오늘 19:00
            assertThat(dose.totalCount()).isEqualTo(42);
            assertThat(dose.doseIndex()).isEqualTo(41);
        }
    }

    @Nested
    @DisplayName("회차 기록 취소")
    class CancelDose {

        @Test
        @DisplayName("성공: 기록이 있으면 삭제")
        void success_deleteRecord() {
            MedicationRecord existing = record(503L, schedule, morning, TODAY, true, NOW);
            when(medicationRecordRepository.findDoseRecordForUpdate(11L, TODAY))
                    .thenReturn(Optional.of(existing));

            service.cancelDose(MEMBER_ID, 101L, 11L, TODAY);

            verify(medicationRecordRepository).delete(existing);
        }

        @Test
        @DisplayName("성공: 기록이 없어도 예외 없이 끝난다")
        void success_noRecord() {
            when(medicationRecordRepository.findDoseRecordForUpdate(11L, TODAY))
                    .thenReturn(Optional.empty());

            service.cancelDose(MEMBER_ID, 101L, 11L, TODAY);

            verify(medicationRecordRepository, never()).delete(any());
        }

        @Test
        @DisplayName("실패: 다른 회원의 회차 취소는 없는 것과 같게 404")
        void fail_otherMember() {
            assertThatThrownBy(() -> service.cancelDose(2L, 101L, 11L, TODAY))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.MEDICATION_SCHEDULE_NOT_FOUND);
        }
    }

    @Nested
    @DisplayName("미션 보상 (오늘 약 기록)")
    class MissionReward {

        private final MissionRewardResponse reward =
                new MissionRewardResponse(MissionCode.DOSE_ALL_RECORDED, "오늘 약 기록", 10, 10);

        @Test
        @DisplayName("성공: 회차 기록 후 같은 날짜로 보상을 판정하고 응답 rewards 에 담는다")
        void success_recordDoseIncludesRewards() {
            // given
            when(medicationRecordRepository.findDoseRecordForUpdate(11L, TODAY))
                    .thenReturn(Optional.empty());
            when(missionRewardService.rewardDoseRecorded(MEMBER_ID, TODAY)).thenReturn(List.of(reward));

            // when
            DoseResponse response = service.recordDose(MEMBER_ID, 101L, 11L, TODAY,
                    new DoseRecordRequest(DoseRecordRequest.Status.SKIPPED, null));

            // then
            assertThat(response.rewards()).containsExactly(reward);
            assertThat(response.status()).isEqualTo(DoseStatus.SKIPPED);
        }

        @Test
        @DisplayName("성공: 보상이 없으면 빈 배열")
        void success_noRewardIsEmptyList() {
            when(medicationRecordRepository.findDoseRecordForUpdate(11L, TODAY))
                    .thenReturn(Optional.empty());

            DoseResponse response = service.recordDose(MEMBER_ID, 101L, 11L, TODAY, taken(null));

            assertThat(response.rewards()).isNotNull().isEmpty();
        }

        @Test
        @DisplayName("성공: 일괄 기록도 기록이 끝난 뒤 보상을 판정해 rewards 에 담는다")
        void success_batchIncludesRewards() {
            when(medicationRecordRepository.findDoseRecordForUpdate(any(), eq(TODAY)))
                    .thenReturn(Optional.empty());
            when(missionRewardService.rewardDoseRecorded(MEMBER_ID, TODAY)).thenReturn(List.of(reward));
            var request = new DoseBatchRequest(TODAY, List.of(new DoseBatchRequest.DoseKey(101L, 11L)), null);

            DailyDoseResponse response = service.recordDosesBatch(MEMBER_ID, request);

            assertThat(response.rewards()).containsExactly(reward);
        }

        @Test
        @DisplayName("실패한 기록은 보상을 판정하지 않는다")
        void noRewardWhenRecordFails() {
            assertThatThrownBy(() -> service.recordDose(MEMBER_ID, 101L, 11L, TODAY.plusDays(1), taken(null)))
                    .isInstanceOf(InvalidInputException.class);
            verify(missionRewardService, never()).rewardDoseRecorded(any(), any());
        }
    }

    @Nested
    @DisplayName("회차 일괄 기록")
    class RecordDosesBatch {

        @Test
        @DisplayName("성공: PLANNED 는 지난 회차는 예정 시각, 아직 오지 않은 회차는 현재 시각으로 기록")
        void success_plannedTime() {
            // given
            when(medicationRecordRepository.findDoseRecordForUpdate(any(), eq(TODAY)))
                    .thenReturn(Optional.empty());
            DailyDoseResponse dayView = new DailyDoseResponse(TODAY, null, List.of(), null);
            when(medicationDoseQueryService.getDailyDoses(MEMBER_ID, TODAY)).thenReturn(dayView);
            var request = new DoseBatchRequest(TODAY, List.of(
                    new DoseBatchRequest.DoseKey(101L, 11L),
                    new DoseBatchRequest.DoseKey(101L, 12L)), DoseBatchRequest.TAKEN_AT_PLANNED);

            // when
            DailyDoseResponse response = service.recordDosesBatch(MEMBER_ID, request);

            // then
            ArgumentCaptor<MedicationRecord> saved = ArgumentCaptor.forClass(MedicationRecord.class);
            verify(medicationRecordRepository, times(2)).save(saved.capture());
            assertThat(saved.getAllValues()).extracting(MedicationRecord::getRealTakeTime)
                    .containsExactly(TODAY.atTime(9, 0), NOW);
            assertThat(saved.getAllValues()).allMatch(MedicationRecord::isTaken);
            assertThat(response.date()).isEqualTo(TODAY);
            assertThat(response.rewards()).isEmpty();
        }

        @Test
        @DisplayName("성공: takenAt 생략 시 모두 현재 시각, 이미 기록된 회차는 덮어쓴다")
        void success_nowAndUpsert() {
            // given
            MedicationRecord skipped = record(503L, schedule, morning, TODAY, false, null);
            when(medicationRecordRepository.findDoseRecordForUpdate(11L, TODAY))
                    .thenReturn(Optional.of(skipped));
            var request = new DoseBatchRequest(TODAY, List.of(new DoseBatchRequest.DoseKey(101L, 11L)), null);

            // when
            service.recordDosesBatch(MEMBER_ID, request);

            // then
            verify(medicationRecordRepository, never()).save(any());
            assertThat(skipped.isTaken()).isTrue();
            assertThat(skipped.getRealTakeTime()).isEqualTo(NOW);
        }

        @Test
        @DisplayName("실패: 다른 회원의 회차가 섞이면 404 (전체 롤백)")
        void fail_otherMemberDose() {
            MedicationSchedule others = schedule(301L, member(2L), "남의 약", TODAY.minusDays(1), 3);
            time(others, 41L, LocalTime.of(9, 0));
            // 남의 스케줄은 회원 범위 조회에서 빠진다 (기본 Optional.empty)
            when(medicationRecordRepository.findDoseRecordForUpdate(11L, TODAY))
                    .thenReturn(Optional.empty());
            var request = new DoseBatchRequest(TODAY, List.of(
                    new DoseBatchRequest.DoseKey(101L, 11L),
                    new DoseBatchRequest.DoseKey(301L, 41L)), null);

            assertThatThrownBy(() -> service.recordDosesBatch(MEMBER_ID, request))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.MEDICATION_SCHEDULE_NOT_FOUND);
        }
    }
}
