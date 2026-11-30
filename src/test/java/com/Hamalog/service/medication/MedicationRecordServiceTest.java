package com.Hamalog.service.medication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.medication.request.MedicationRecordCreateRequest;
import com.Hamalog.dto.medication.request.MedicationRecordUpdateRequest;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.medication.DuplicateMedicationRecordException;
import com.Hamalog.exception.medication.MedicationRecordNotFoundException;
import com.Hamalog.exception.medication.MedicationScheduleNotFoundException;
import com.Hamalog.exception.medication.MedicationTimeNotFoundException;
import com.Hamalog.exception.validation.InvalidInputException;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.repository.medication.MedicationTimeRepository;
import com.Hamalog.repository.member.MemberRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@DisplayName("MedicationRecordService Tests")
class MedicationRecordServiceTest {

    @Mock
    private MedicationRecordRepository medicationRecordRepository;
    
    @Mock
    private MedicationScheduleRepository medicationScheduleRepository;
    
    @Mock
    private MedicationTimeRepository medicationTimeRepository;
    
    @Mock
    private MemberRepository memberRepository;

    private MedicationRecordService medicationRecordService;

    // 고정 시각: 2026-11-29 12:00 (Asia/Seoul)
    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);

    private Member mockMember;
    private MedicationSchedule mockSchedule;
    private MedicationTime mockTime;
    private MedicationRecord mockRecord;
    private MedicationRecordCreateRequest createRequest;
    private MedicationRecordUpdateRequest updateRequest;

    @BeforeEach
    void setUp() {
        medicationRecordService = new MedicationRecordService(
                medicationRecordRepository,
                medicationScheduleRepository,
                medicationTimeRepository,
                memberRepository,
                FIXED_CLOCK
        );

        // Create mock objects - no stubbing here to avoid unnecessary stubbing exceptions
        mockMember = mock(Member.class);
        mockSchedule = mock(MedicationSchedule.class);
        mockTime = mock(MedicationTime.class);
        mockRecord = mock(MedicationRecord.class);

        // Create request objects
        createRequest = new MedicationRecordCreateRequest(1L, 1L, true, NOW.minusHours(1), null);
        updateRequest = new MedicationRecordUpdateRequest(true, NOW.minusHours(1));
    }

    @Test
    @DisplayName("Should get medication records by schedule ID successfully")
    void getMedicationRecords_WithValidScheduleId_ShouldReturnRecords() {
        // given
        Long scheduleId = 1L;
        List<MedicationRecord> expectedRecords = Arrays.asList(mockRecord);
        when(medicationScheduleRepository.existsById(scheduleId)).thenReturn(true);
        when(medicationRecordRepository.findAllByMedicationSchedule_MedicationScheduleId(scheduleId))
                .thenReturn(expectedRecords);

        // when
        List<MedicationRecord> result = medicationRecordService.getMedicationRecords(scheduleId);

        // then
        assertThat(result).isEqualTo(expectedRecords);
        verify(medicationScheduleRepository).existsById(scheduleId);
        verify(medicationRecordRepository).findAllByMedicationSchedule_MedicationScheduleId(scheduleId);
    }

    @Test
    @DisplayName("Should get medication record by ID successfully")
    void getMedicationRecord_WithValidId_ShouldReturnRecord() {
        // given
        Long recordId = 1L;
        when(medicationRecordRepository.findById(recordId)).thenReturn(Optional.of(mockRecord));

        // when
        MedicationRecord result = medicationRecordService.getMedicationRecord(recordId);

        // then
        assertThat(result).isEqualTo(mockRecord);
        verify(medicationRecordRepository).findById(recordId);
    }

    @Test
    @DisplayName("Should throw exception when medication record not found")
    void getMedicationRecord_WithInvalidId_ShouldThrowException() {
        // given
        Long recordId = 999L;
        when(medicationRecordRepository.findById(recordId)).thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> medicationRecordService.getMedicationRecord(recordId))
                .isInstanceOf(MedicationRecordNotFoundException.class);
        
        verify(medicationRecordRepository).findById(recordId);
    }

    @Test
    @DisplayName("Should create medication record successfully")
    void createMedicationRecord_WithValidRequest_ShouldReturnSavedRecord() {
        // given
        when(medicationScheduleRepository.findById(createRequest.medicationScheduleId()))
                .thenReturn(Optional.of(mockSchedule));
        when(medicationTimeRepository.findById(createRequest.medicationTimeId()))
                .thenReturn(Optional.of(mockTime));

        // Mock the relationship between MedicationTime and MedicationSchedule
        when(mockTime.getMedicationSchedule()).thenReturn(mockSchedule);
        when(mockSchedule.getMedicationScheduleId()).thenReturn(1L);
        when(mockSchedule.acceptsRecord(any(), any(), anyBoolean(), any())).thenReturn(true);

        when(medicationRecordRepository.save(any(MedicationRecord.class))).thenReturn(mockRecord);

        // when
        MedicationRecord result = medicationRecordService.createMedicationRecord(createRequest);

        // then
        assertThat(result).isEqualTo(mockRecord);
        verify(medicationScheduleRepository).findById(createRequest.medicationScheduleId());
        verify(medicationTimeRepository).findById(createRequest.medicationTimeId());
        verify(medicationRecordRepository).save(any(MedicationRecord.class));
    }

    @Test
    @DisplayName("Should throw exception when medication schedule not found during creation")
    void createMedicationRecord_WithInvalidScheduleId_ShouldThrowException() {
        // given
        when(medicationScheduleRepository.findById(createRequest.medicationScheduleId()))
                .thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> medicationRecordService.createMedicationRecord(createRequest))
                .isInstanceOf(MedicationScheduleNotFoundException.class);
        
        verify(medicationScheduleRepository).findById(createRequest.medicationScheduleId());
        verify(medicationTimeRepository, never()).findById(anyLong());
        verify(medicationRecordRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should throw exception when medication time not found during creation")
    void createMedicationRecord_WithInvalidTimeId_ShouldThrowException() {
        // given
        when(medicationScheduleRepository.findById(createRequest.medicationScheduleId()))
                .thenReturn(Optional.of(mockSchedule));
        when(medicationTimeRepository.findById(createRequest.medicationTimeId()))
                .thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> medicationRecordService.createMedicationRecord(createRequest))
                .isInstanceOf(MedicationTimeNotFoundException.class);
        
        verify(medicationScheduleRepository).findById(createRequest.medicationScheduleId());
        verify(medicationTimeRepository).findById(createRequest.medicationTimeId());
        verify(medicationRecordRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should update medication record successfully")
    void updateMedicationRecord_WithValidData_ShouldReturnUpdatedRecord() {
        // given
        Long recordId = 1L;
        when(medicationRecordRepository.findById(recordId)).thenReturn(Optional.of(mockRecord));
        when(medicationRecordRepository.save(mockRecord)).thenReturn(mockRecord);
        when(mockRecord.getScheduledDate()).thenReturn(NOW.toLocalDate());
        when(mockRecord.getMedicationSchedule()).thenReturn(mockSchedule);
        when(mockRecord.getMedicationTime()).thenReturn(mockTime);
        when(mockSchedule.acceptsRecord(mockTime, NOW.toLocalDate(), true, NOW.toLocalDate())).thenReturn(true);

        // when
        MedicationRecord result = medicationRecordService.updateMedicationRecord(recordId, updateRequest);

        // then
        assertThat(result).isEqualTo(mockRecord);
        verify(medicationRecordRepository).findById(recordId);
        verify(mockRecord).update(updateRequest.isTakeMedication(), updateRequest.realTakeTime());
        verify(medicationRecordRepository).save(mockRecord);
    }

    @Test
    @DisplayName("Should throw exception when updating non-existent medication record")
    void updateMedicationRecord_WithInvalidId_ShouldThrowException() {
        // given
        Long recordId = 999L;
        when(medicationRecordRepository.findById(recordId)).thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> medicationRecordService.updateMedicationRecord(recordId, updateRequest))
                .isInstanceOf(MedicationRecordNotFoundException.class);
        
        verify(medicationRecordRepository).findById(recordId);
        verify(medicationRecordRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should delete medication record successfully")
    void deleteMedicationRecord_WithValidId_ShouldDeleteRecord() {
        // given
        Long recordId = 1L;
        when(medicationRecordRepository.findById(recordId)).thenReturn(Optional.of(mockRecord));

        // when
        medicationRecordService.deleteMedicationRecord(recordId);

        // then
        verify(medicationRecordRepository).findById(recordId);
        verify(medicationRecordRepository).delete(mockRecord);
    }

    @Test
    @DisplayName("Should throw exception when deleting non-existent medication record")
    void deleteMedicationRecord_WithInvalidId_ShouldThrowException() {
        // given
        Long recordId = 999L;
        when(medicationRecordRepository.findById(recordId)).thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> medicationRecordService.deleteMedicationRecord(recordId))
                .isInstanceOf(MedicationRecordNotFoundException.class);
        
        verify(medicationRecordRepository).findById(recordId);
        verify(medicationRecordRepository, never()).delete(any());
    }

    @Test
    @DisplayName("일괄 API 소유권: 내 스케줄이면 true (회원 ID 비교)")
    void isScheduleOwnedBy_WithOwner_ShouldReturnTrue() {
        // given
        when(medicationScheduleRepository.findById(1L)).thenReturn(Optional.of(mockSchedule));
        when(mockSchedule.getMember()).thenReturn(mockMember);
        when(mockMember.getMemberId()).thenReturn(7L);

        // when & then
        assertThat(medicationRecordService.isScheduleOwnedBy(1L, 7L)).isTrue();
    }

    @Test
    @DisplayName("일괄 API 소유권: 남의 스케줄이면 false")
    void isScheduleOwnedBy_WithOtherMember_ShouldReturnFalse() {
        // given
        when(medicationScheduleRepository.findById(1L)).thenReturn(Optional.of(mockSchedule));
        when(mockSchedule.getMember()).thenReturn(mockMember);
        when(mockMember.getMemberId()).thenReturn(7L);

        // when & then
        assertThat(medicationRecordService.isScheduleOwnedBy(1L, 8L)).isFalse();
    }

    @Test
    @DisplayName("일괄 API 소유권: 없는 스케줄·회원 ID 없음이면 false")
    void isScheduleOwnedBy_WithNonExistentScheduleOrNullMember_ShouldReturnFalse() {
        // given
        when(medicationScheduleRepository.findById(999L)).thenReturn(Optional.empty());

        // when & then
        assertThat(medicationRecordService.isScheduleOwnedBy(999L, 7L)).isFalse();
        assertThat(medicationRecordService.isScheduleOwnedBy(1L, null)).isFalse();
        assertThat(medicationRecordService.isScheduleOwnedBy(null, 7L)).isFalse();
    }

    @Test
    @DisplayName("일괄 API 소유권: 기록의 스케줄이 내 것이면 true, 남의 것·없는 기록이면 false")
    void isRecordOwnedBy_ComparesMemberId() {
        // given
        when(medicationRecordRepository.findById(1L)).thenReturn(Optional.of(mockRecord));
        when(medicationRecordRepository.findById(999L)).thenReturn(Optional.empty());
        when(mockRecord.getMedicationSchedule()).thenReturn(mockSchedule);
        when(mockSchedule.getMember()).thenReturn(mockMember);
        when(mockMember.getMemberId()).thenReturn(7L);

        // when & then
        assertThat(medicationRecordService.isRecordOwnedBy(1L, 7L)).isTrue();
        assertThat(medicationRecordService.isRecordOwnedBy(1L, 8L)).isFalse();
        assertThat(medicationRecordService.isRecordOwnedBy(999L, 7L)).isFalse();
        assertThat(medicationRecordService.isRecordOwnedBy(null, 7L)).isFalse();
    }

    @Test
    @DisplayName("Should return true when user is owner of record")
    void isOwnerOfRecord_WithValidOwner_ShouldReturnTrue() {
        // given
        Long recordId = 1L;
        String loginId = "testUser";
        when(medicationRecordRepository.findById(recordId)).thenReturn(Optional.of(mockRecord));
        when(mockRecord.getMedicationSchedule()).thenReturn(mockSchedule);
        when(mockSchedule.getMember()).thenReturn(mockMember);
        when(mockMember.getLoginId()).thenReturn(loginId);

        // when
        boolean result = medicationRecordService.isOwnerOfRecord(recordId, loginId);

        // then
        assertThat(result).isTrue();
        verify(medicationRecordRepository).findById(recordId);
    }

    @Test
    @DisplayName("Should return false when user is not owner of record")
    void isOwnerOfRecord_WithInvalidOwner_ShouldReturnFalse() {
        // given
        Long recordId = 1L;
        String loginId = "otherUser";
        when(medicationRecordRepository.findById(recordId)).thenReturn(Optional.of(mockRecord));
        when(mockRecord.getMedicationSchedule()).thenReturn(mockSchedule);
        when(mockSchedule.getMember()).thenReturn(mockMember);
        when(mockMember.getLoginId()).thenReturn("testUser");

        // when
        boolean result = medicationRecordService.isOwnerOfRecord(recordId, loginId);

        // then
        assertThat(result).isFalse();
        verify(medicationRecordRepository).findById(recordId);
    }

    @Test
    @DisplayName("Should return false when record not found")
    void isOwnerOfRecord_WithNonExistentRecord_ShouldReturnFalse() {
        // given
        Long recordId = 999L;
        String loginId = "testUser";
        when(medicationRecordRepository.findById(recordId)).thenReturn(Optional.empty());

        // when
        boolean result = medicationRecordService.isOwnerOfRecord(recordId, loginId);

        // then
        assertThat(result).isFalse();
        verify(medicationRecordRepository).findById(recordId);
    }

    @Nested
    @DisplayName("복용 회차 날짜(scheduledDate) 규칙")
    class ScheduledDateRules {

        private void stubValidScheduleAndTime() {
            when(medicationScheduleRepository.findById(1L)).thenReturn(Optional.of(mockSchedule));
            when(medicationTimeRepository.findById(1L)).thenReturn(Optional.of(mockTime));
            when(mockTime.getMedicationSchedule()).thenReturn(mockSchedule);
            lenient().when(mockTime.getMedicationTimeId()).thenReturn(1L);
            when(mockSchedule.getMedicationScheduleId()).thenReturn(1L);
            lenient().when(mockSchedule.getMember()).thenReturn(mockMember);
            lenient().when(medicationRecordRepository.save(any(MedicationRecord.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));
            // 그 날짜에 회차가 있다 (복약 기간·적용일·복용 끝내기 규칙은 아래 DoseLifecycle 에서 실제 엔티티로)
            lenient().when(mockSchedule.acceptsRecord(any(), any(), anyBoolean(), any())).thenReturn(true);
        }

        @Test
        @DisplayName("성공: 요청한 scheduledDate 로 저장")
        void success_withRequestedDate() {
            // given
            stubValidScheduleAndTime();
            LocalDate requested = LocalDate.of(2026, 11, 27);
            var request = new MedicationRecordCreateRequest(1L, 1L, false, null, requested);

            // when
            MedicationRecord result = medicationRecordService.createMedicationRecord(request);

            // then
            assertThat(result.getScheduledDate()).isEqualTo(requested);
        }

        @Test
        @DisplayName("성공: scheduledDate 생략 시 실제 복용 시간의 논리적 날짜 (04:00 이전이면 전날)")
        void success_resolvedFromRealTakeTime() {
            // given
            stubValidScheduleAndTime();
            var request = new MedicationRecordCreateRequest(
                    1L, 1L, true, LocalDateTime.of(2026, 11, 29, 1, 30), null);

            // when
            MedicationRecord result = medicationRecordService.createMedicationRecord(request);

            // then
            assertThat(result.getScheduledDate()).isEqualTo(LocalDate.of(2026, 11, 28));
        }

        @Test
        @DisplayName("성공: scheduledDate·실제 복용 시간 모두 없으면 오늘")
        void success_defaultsToToday() {
            // given
            stubValidScheduleAndTime();
            var request = new MedicationRecordCreateRequest(1L, 1L, false, null, null);

            // when
            MedicationRecord result = medicationRecordService.createMedicationRecord(request);

            // then
            assertThat(result.getScheduledDate()).isEqualTo(NOW.toLocalDate());
        }

        @Test
        @DisplayName("실패: 미래 scheduledDate 는 INVALID_PARAMETER")
        void fail_futureDate() {
            // given
            stubValidScheduleAndTime();
            var request = new MedicationRecordCreateRequest(1L, 1L, false, null, NOW.toLocalDate().plusDays(1));

            // when & then
            assertThatThrownBy(() -> medicationRecordService.createMedicationRecord(request))
                    .isInstanceOf(InvalidInputException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_PARAMETER);
            verify(medicationRecordRepository, never()).save(any());
        }

        @Test
        @DisplayName("실패: 같은 복약 시간·날짜에 기록이 있으면 DUPLICATE_MEDICATION_RECORD")
        void fail_duplicate() {
            // given
            stubValidScheduleAndTime();
            LocalDate date = LocalDate.of(2026, 11, 28);
            when(medicationRecordRepository.existsByMedicationTime_MedicationTimeIdAndScheduledDate(1L, date))
                    .thenReturn(true);
            var request = new MedicationRecordCreateRequest(1L, 1L, true, null, date);

            // when & then
            assertThatThrownBy(() -> medicationRecordService.createMedicationRecord(request))
                    .isInstanceOf(DuplicateMedicationRecordException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.DUPLICATE_MEDICATION_RECORD);
            verify(medicationRecordRepository, never()).save(any());
        }

        @Test
        @DisplayName("실패: 일괄 생성도 같은 규칙 - 중복 회차가 있으면 409, 미래 날짜면 400")
        void fail_batchAppliesSameRules() {
            // given
            stubValidScheduleAndTime();
            LocalDate date = LocalDate.of(2026, 11, 28);
            when(medicationRecordRepository.existsByMedicationTime_MedicationTimeIdAndScheduledDate(1L, date))
                    .thenReturn(true);
            var duplicate = new MedicationRecordCreateRequest(1L, 1L, true, null, date);
            var future = new MedicationRecordCreateRequest(1L, 1L, true, null, NOW.toLocalDate().plusDays(2));

            // when & then
            assertThatThrownBy(() -> medicationRecordService.createMedicationRecordsBatch(List.of(duplicate)))
                    .isInstanceOf(DuplicateMedicationRecordException.class);
            assertThatThrownBy(() -> medicationRecordService.createMedicationRecordsBatch(List.of(future)))
                    .isInstanceOf(InvalidInputException.class);
            verify(medicationRecordRepository, never()).save(any());
        }

        @Test
        @DisplayName("실패: 삭제된 복용 시간은 삭제 이후 회차를 기록할 수 없다 (삭제 전 회차는 가능)")
        void fail_deletedTimeAfterDeletion() {
            // given
            stubValidScheduleAndTime();
            when(mockTime.isDeleted()).thenReturn(true);
            when(mockTime.getTakeTime()).thenReturn(java.time.LocalTime.of(8, 0));
            // 2026-11-28 10:00 에 삭제 → 11-28 08:00 회차는 유효, 11-29 08:00 회차는 없음
            LocalDateTime deletedAt = LocalDateTime.of(2026, 11, 28, 10, 0);
            when(mockTime.isDeletedAt(any())).thenAnswer(inv -> !((LocalDateTime) inv.getArgument(0)).isBefore(deletedAt));
            var afterDeletion = new MedicationRecordCreateRequest(1L, 1L, false, null, LocalDate.of(2026, 11, 29));
            var beforeDeletion = new MedicationRecordCreateRequest(1L, 1L, false, null, LocalDate.of(2026, 11, 28));

            // when & then
            assertThatThrownBy(() -> medicationRecordService.createMedicationRecord(afterDeletion))
                    .isInstanceOf(MedicationTimeNotFoundException.class);
            assertThat(medicationRecordService.createMedicationRecord(beforeDeletion).getScheduledDate())
                    .isEqualTo(LocalDate.of(2026, 11, 28));
        }

        @Test
        @DisplayName("실패: 일괄 생성에서 다른 스케줄의 복약 시간이면 없는 시각과 같은 404 TIME_NOT_FOUND")
        void fail_batchTimeOfOtherSchedule() {
            // given
            MedicationSchedule otherSchedule = mock(MedicationSchedule.class);
            when(otherSchedule.getMedicationScheduleId()).thenReturn(2L);
            when(medicationScheduleRepository.findById(1L)).thenReturn(Optional.of(mockSchedule));
            when(medicationTimeRepository.findById(1L)).thenReturn(Optional.of(mockTime));
            when(mockTime.getMedicationSchedule()).thenReturn(otherSchedule);
            when(mockSchedule.getMedicationScheduleId()).thenReturn(1L);
            var request = new MedicationRecordCreateRequest(1L, 1L, true, null, NOW.toLocalDate());

            // when & then
            assertThatThrownBy(() -> medicationRecordService.createMedicationRecordsBatch(List.of(request)))
                    .isInstanceOf(MedicationTimeNotFoundException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.MEDICATION_TIME_NOT_FOUND);
        }
    }

    @Nested
    @DisplayName("회차가 없는 날짜는 기록할 수 없다 (하루 회차 조회와 같은 규칙)")
    class DoseLifecycle {

        private MedicationSchedule schedule;
        private MedicationTime morning;

        @BeforeEach
        void givenSchedule() {
            schedule = new MedicationSchedule(mockMember, "혈압약", null, null, null,
                    LocalDate.of(2026, 11, 20), 14, 1, com.Hamalog.domain.medication.AlarmType.SOUND);
            org.springframework.test.util.ReflectionTestUtils.setField(schedule, "medicationScheduleId", 1L);
            morning = schedule.addMedicationTime(java.time.LocalTime.of(8, 0));
            org.springframework.test.util.ReflectionTestUtils.setField(morning, "medicationTimeId", 1L);
            lenient().when(medicationScheduleRepository.findById(1L)).thenReturn(Optional.of(schedule));
            lenient().when(medicationTimeRepository.findById(1L)).thenReturn(Optional.of(morning));
        }

        @Test
        @DisplayName("복용을 끝낸 뒤의 회차는 400 INVALID_DOSE_DATE (끝내기 전 회차는 기록 가능)")
        void afterFinish() {
            schedule.finish(LocalDateTime.of(2026, 11, 27, 12, 0));

            assertThatThrownBy(() -> medicationRecordService.createMedicationRecord(
                    new MedicationRecordCreateRequest(1L, 1L, true, null, LocalDate.of(2026, 11, 28))))
                    .isInstanceOf(InvalidInputException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_DOSE_DATE);
            when(medicationRecordRepository.save(any(MedicationRecord.class))).thenAnswer(inv -> inv.getArgument(0));
            assertThat(medicationRecordService.createMedicationRecord(
                    new MedicationRecordCreateRequest(1L, 1L, true, null, LocalDate.of(2026, 11, 27))).getScheduledDate())
                    .isEqualTo(LocalDate.of(2026, 11, 27));
        }

        @Test
        @DisplayName("나중에 추가한 시각의 적용일 전 회차는 400")
        void beforeEffectiveFrom() {
            MedicationTime added = new MedicationTime(schedule, java.time.LocalTime.of(20, 0), LocalDate.of(2026, 11, 28));
            org.springframework.test.util.ReflectionTestUtils.setField(added, "medicationTimeId", 2L);
            schedule.getMedicationTimes().add(added);
            when(medicationTimeRepository.findById(2L)).thenReturn(Optional.of(added));

            assertThatThrownBy(() -> medicationRecordService.createMedicationRecord(
                    new MedicationRecordCreateRequest(1L, 2L, false, null, LocalDate.of(2026, 11, 27))))
                    .isInstanceOf(InvalidInputException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_DOSE_DATE);
        }

        @Test
        @DisplayName("오늘 포함 7일보다 오래된 회차는 400 INVALID_DOSE_DATE (UX D8, PUT /medication-doses 와 같음)")
        void beyondBackfillWindow() {
            assertThatThrownBy(() -> medicationRecordService.createMedicationRecord(
                    new MedicationRecordCreateRequest(1L, 1L, true, null, LocalDate.of(2026, 11, 22))))
                    .isInstanceOf(InvalidInputException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_DOSE_DATE);
        }

        @Test
        @DisplayName("끝낸 날에는 끝낸 뒤 회차도 기록할 수 있다 (R4-008), 다음 날부터는 400")
        void finishDayAcceptsLateDose() {
            when(medicationRecordRepository.save(any(MedicationRecord.class))).thenAnswer(inv -> inv.getArgument(0));
            MedicationTime evening = schedule.addMedicationTime(java.time.LocalTime.of(20, 0));
            org.springframework.test.util.ReflectionTestUtils.setField(evening, "medicationTimeId", 2L);
            when(medicationTimeRepository.findById(2L)).thenReturn(Optional.of(evening));

            schedule.finish(NOW); // 오늘 12:00 에 끝냄
            assertThat(medicationRecordService.createMedicationRecord(
                    new MedicationRecordCreateRequest(1L, 2L, false, null, NOW.toLocalDate())).getScheduledDate())
                    .isEqualTo(NOW.toLocalDate());

            ReflectionTestUtils.setField(schedule, "finishedAt", NOW.minusDays(1)); // 어제 끝냄
            assertThatThrownBy(() -> medicationRecordService.createMedicationRecord(
                    new MedicationRecordCreateRequest(1L, 2L, false, null, NOW.toLocalDate().minusDays(1))))
                    .isInstanceOf(InvalidInputException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_DOSE_DATE);
        }

        @Test
        @DisplayName("수정(단건·일괄)도 같은 규칙: 미래 복용 시각 400 INVALID_PARAMETER, 기록 가능 기간 밖 기록 400 INVALID_DOSE_DATE")
        void updatesApplySameRules() {
            MedicationRecord recent = new MedicationRecord(schedule, morning, LocalDate.of(2026, 11, 28), true,
                    LocalDateTime.of(2026, 11, 28, 8, 0));
            MedicationRecord old = new MedicationRecord(schedule, morning, LocalDate.of(2026, 11, 21), true,
                    LocalDateTime.of(2026, 11, 21, 8, 0));
            when(medicationRecordRepository.findById(10L)).thenReturn(Optional.of(recent));
            when(medicationRecordRepository.findById(11L)).thenReturn(Optional.of(old));
            LocalDateTime future = LocalDateTime.of(2099, 1, 1, 9, 0);

            assertThatThrownBy(() -> medicationRecordService.updateMedicationRecord(
                    10L, new MedicationRecordUpdateRequest(true, future)))
                    .isInstanceOf(InvalidInputException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_PARAMETER);
            assertThatThrownBy(() -> medicationRecordService.updateMedicationRecordsBatch(List.of(
                    new com.Hamalog.dto.medication.request.MedicationRecordBatchUpdateItem(10L, true, future))))
                    .isInstanceOf(InvalidInputException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_PARAMETER);
            assertThatThrownBy(() -> medicationRecordService.updateMedicationRecord(
                    11L, new MedicationRecordUpdateRequest(false, null)))
                    .isInstanceOf(InvalidInputException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_DOSE_DATE);
            assertThatThrownBy(() -> medicationRecordService.updateMedicationRecordsBatch(List.of(
                    new com.Hamalog.dto.medication.request.MedicationRecordBatchUpdateItem(11L, false, null))))
                    .isInstanceOf(InvalidInputException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_DOSE_DATE);
            assertThat(recent.getRealTakeTime()).as("실패한 수정은 반영되지 않음").isEqualTo(LocalDateTime.of(2026, 11, 28, 8, 0));
        }

        @Test
        @DisplayName("복약 기간 밖(시작 전) 회차는 400")
        void outsidePeriod() {
            assertThatThrownBy(() -> medicationRecordService.createMedicationRecord(
                    new MedicationRecordCreateRequest(1L, 1L, false, null, LocalDate.of(2026, 11, 19))))
                    .isInstanceOf(InvalidInputException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_DOSE_DATE);
        }
    }
}
