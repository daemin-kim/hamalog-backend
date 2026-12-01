package com.Hamalog.service.medication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.medication.request.MedicationTimeCreateRequest;
import com.Hamalog.dto.medication.request.MedicationTimeUpdateRequest;
import com.Hamalog.dto.medication.response.MedicationTimeResponse;
import com.Hamalog.exception.medication.MedicationScheduleNotFoundException;
import com.Hamalog.exception.medication.MedicationTimeNotFoundException;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.repository.medication.MedicationTimeRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Arrays;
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
@DisplayName("MedicationTimeService 테스트")
class MedicationTimeServiceTest {

    private static final Long MEMBER_ID = 1L;

    @Mock
    private MedicationTimeRepository medicationTimeRepository;

    @Mock
    private MedicationScheduleRepository medicationScheduleRepository;

    @Mock
    private com.Hamalog.repository.medication.MedicationRecordRepository medicationRecordRepository;

    private MedicationTimeService medicationTimeService;

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);

    private Member mockMember;
    private MedicationSchedule mockSchedule;
    private MedicationTime mockTime;

    @BeforeEach
    void setUp() {
        medicationTimeService = new MedicationTimeService(
                medicationTimeRepository,
                medicationScheduleRepository,
                medicationRecordRepository,
                Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE)
        );

        // Mock Member 설정
        mockMember = mock(Member.class);
        lenient().when(mockMember.getMemberId()).thenReturn(1L);

        // Mock Schedule 설정
        mockSchedule = mock(MedicationSchedule.class);
        lenient().when(mockSchedule.getMedicationScheduleId()).thenReturn(1L);
        lenient().when(mockSchedule.getMember()).thenReturn(mockMember);

        // Mock Time 설정
        mockTime = mock(MedicationTime.class);
        lenient().when(mockTime.getMedicationTimeId()).thenReturn(1L);
        lenient().when(mockTime.getMedicationSchedule()).thenReturn(mockSchedule);
        lenient().when(mockTime.getTakeTime()).thenReturn(LocalTime.of(9, 0));
    }

    @Nested
    @DisplayName("스케줄별 알림 시간 목록 조회")
    class GetMedicationTimes {

        @Test
        @DisplayName("성공: 유효한 스케줄 ID로 조회")
        void success() {
            // given
            Long scheduleId = 1L;
            MedicationTime time2 = mock(MedicationTime.class);
            when(time2.getMedicationTimeId()).thenReturn(2L);
            when(time2.getMedicationSchedule()).thenReturn(mockSchedule);
            when(time2.getTakeTime()).thenReturn(LocalTime.of(18, 0));

            when(medicationScheduleRepository.existsByMedicationScheduleIdAndMember_MemberId(scheduleId, MEMBER_ID)).thenReturn(true);
            when(medicationTimeRepository.findByMedicationSchedule_MedicationScheduleIdAndDeletedAtIsNullOrderByTakeTimeAsc(scheduleId))
                    .thenReturn(Arrays.asList(mockTime, time2));

            // when
            List<MedicationTimeResponse> result = medicationTimeService.getMedicationTimes(MEMBER_ID, scheduleId);

            // then
            assertThat(result).hasSize(2);
            assertThat(result.get(0).takeTime()).isEqualTo(LocalTime.of(9, 0));
            assertThat(result.get(1).takeTime()).isEqualTo(LocalTime.of(18, 0));
            verify(medicationScheduleRepository).existsByMedicationScheduleIdAndMember_MemberId(scheduleId, MEMBER_ID);
        }

        @Test
        @DisplayName("실패: 존재하지 않는 스케줄 ID")
        void fail_scheduleNotFound() {
            // given
            Long scheduleId = 999L;
            when(medicationScheduleRepository.existsByMedicationScheduleIdAndMember_MemberId(scheduleId, MEMBER_ID)).thenReturn(false);

            // when & then
            assertThatThrownBy(() -> medicationTimeService.getMedicationTimes(MEMBER_ID, scheduleId))
                    .isInstanceOf(MedicationScheduleNotFoundException.class);
        }
    }

    @Nested
    @DisplayName("알림 시간 단건 조회")
    class GetMedicationTime {

        @Test
        @DisplayName("성공: 유효한 시간 ID로 조회")
        void success() {
            // given
            Long timeId = 1L;
            when(medicationTimeRepository.findByIdAndMemberIdWithSchedule(timeId, MEMBER_ID))
                    .thenReturn(Optional.of(mockTime));

            // when
            MedicationTimeResponse result = medicationTimeService.getMedicationTime(MEMBER_ID, timeId);

            // then
            assertThat(result.medicationTimeId()).isEqualTo(1L);
            assertThat(result.takeTime()).isEqualTo(LocalTime.of(9, 0));
        }

        @Test
        @DisplayName("실패: 존재하지 않는 시간 ID")
        void fail_timeNotFound() {
            // given
            Long timeId = 999L;
            when(medicationTimeRepository.findByIdAndMemberIdWithSchedule(timeId, MEMBER_ID))
                    .thenReturn(Optional.empty());

            // when & then
            assertThatThrownBy(() -> medicationTimeService.getMedicationTime(MEMBER_ID, timeId))
                    .isInstanceOf(MedicationTimeNotFoundException.class);
        }
    }

    @Nested
    @DisplayName("알림 시간 생성")
    class CreateMedicationTime {

        @Test
        @DisplayName("성공: 유효한 요청으로 생성")
        void success() {
            // given
            Long scheduleId = 1L;
            MedicationTimeCreateRequest request = new MedicationTimeCreateRequest(LocalTime.of(12, 30));

            MedicationTime savedTime = mock(MedicationTime.class);
            when(savedTime.getMedicationTimeId()).thenReturn(2L);
            when(savedTime.getMedicationSchedule()).thenReturn(mockSchedule);
            when(savedTime.getTakeTime()).thenReturn(LocalTime.of(12, 30));

            when(medicationScheduleRepository.findByIdAndMemberIdForUpdate(scheduleId, MEMBER_ID)).thenReturn(Optional.of(mockSchedule));
            when(medicationTimeRepository.save(any(MedicationTime.class))).thenReturn(savedTime);

            // when
            MedicationTimeResponse result = medicationTimeService.createMedicationTime(MEMBER_ID, scheduleId, request);

            // then
            assertThat(result.medicationTimeId()).isEqualTo(2L);
            assertThat(result.takeTime()).isEqualTo(LocalTime.of(12, 30));
            verify(medicationTimeRepository).save(any(MedicationTime.class));
        }

        @Test
        @DisplayName("실패: 존재하지 않는 스케줄")
        void fail_scheduleNotFound() {
            // given
            Long scheduleId = 999L;
            MedicationTimeCreateRequest request = new MedicationTimeCreateRequest(LocalTime.of(12, 30));

            when(medicationScheduleRepository.findByIdAndMemberIdForUpdate(scheduleId, MEMBER_ID)).thenReturn(Optional.empty());

            // when & then
            assertThatThrownBy(() -> medicationTimeService.createMedicationTime(MEMBER_ID, scheduleId, request))
                    .isInstanceOf(MedicationScheduleNotFoundException.class);
        }
    }

    @Nested
    @DisplayName("알림 시간 수정")
    class UpdateMedicationTime {

        private MedicationTime oldTime;

        @BeforeEach
        void givenOldTime() {
            oldTime = new MedicationTime(mockSchedule, LocalTime.of(9, 0), LocalDate.of(2026, 11, 1));
            org.springframework.test.util.ReflectionTestUtils.setField(oldTime, "medicationTimeId", 1L);
            lenient().when(medicationTimeRepository.findByIdAndMemberIdWithSchedule(1L, MEMBER_ID)).thenReturn(Optional.of(oldTime));
            lenient().when(medicationScheduleRepository.findByIdAndMemberIdForUpdate(1L, MEMBER_ID)).thenReturn(Optional.of(mockSchedule));
            lenient().when(medicationTimeRepository.save(any(MedicationTime.class))).thenAnswer(invocation -> {
                MedicationTime saved = invocation.getArgument(0);
                org.springframework.test.util.ReflectionTestUtils.setField(saved, "medicationTimeId", 2L);
                return saved;
            });
        }

        @Test
        @DisplayName("성공: 옛 시각을 끝내고 새 시각을 만든다 - 오늘 옛 시각에 기록이 없으면 새 시각은 오늘부터, 옛 시각은 오늘 회차부터 없음")
        void success_replacesTimeFromToday() {
            when(medicationRecordRepository.existsByMedicationTime_MedicationTimeIdAndScheduledDate(1L, NOW.toLocalDate()))
                    .thenReturn(false);

            MedicationTimeResponse result = medicationTimeService.updateMedicationTime(
                    MEMBER_ID, 1L, new MedicationTimeUpdateRequest(LocalTime.of(14, 0)));

            assertThat(result.medicationTimeId()).as("새 시각 ID").isEqualTo(2L);
            assertThat(result.takeTime()).isEqualTo(LocalTime.of(14, 0));
            assertThat(result.effectiveFrom()).isEqualTo(NOW.toLocalDate());
            // 옛 시각은 그대로 (지난 회차의 예정 시각·늦게 먹음 판정이 바뀌지 않음)
            assertThat(oldTime.getTakeTime()).isEqualTo(LocalTime.of(9, 0));
            assertThat(oldTime.getDeletedAt()).isEqualTo(NOW.toLocalDate().atTime(4, 0));
            assertThat(oldTime.isEndedWithRecord()).as("기록 없이 끝남 - 오늘 [되돌리기] 없음 (리뷰 M1)").isFalse();
            ArgumentCaptor<MedicationTime> saved = ArgumentCaptor.forClass(MedicationTime.class);
            verify(medicationTimeRepository).save(saved.capture());
            assertThat(saved.getValue().getCreatedAt()).isEqualTo(NOW);
        }

        @Test
        @DisplayName("성공: 오늘 옛 시각에 기록이 있으면 그 회차는 남기고 새 시각은 내일부터 (같은 날 회차 중복 없음)")
        void success_recordedTodayKeepsOldDose() {
            when(medicationRecordRepository.existsByMedicationTime_MedicationTimeIdAndScheduledDate(1L, NOW.toLocalDate()))
                    .thenReturn(true);

            MedicationTimeResponse result = medicationTimeService.updateMedicationTime(
                    MEMBER_ID, 1L, new MedicationTimeUpdateRequest(LocalTime.of(8, 0)));

            assertThat(result.effectiveFrom()).isEqualTo(NOW.toLocalDate().plusDays(1));
            // 옛 시각은 오늘 04:00 에 끝나고, 오늘 회차는 기록이 있어 남는다 (MedicationSchedule#hasDose 의 지운 날 예외, UX D50)
            assertThat(oldTime.getDeletedAt()).isEqualTo(NOW.toLocalDate().atTime(4, 0));
            assertThat(oldTime.isEndedWithRecord()).as("취소한 뒤 오늘 [되돌리기]를 받는다").isTrue();
        }

        @Test
        @DisplayName("성공: 옛 시각이 아직 적용 전(내일부터)이면 새 시각도 그 적용일부터 (같은 날 두 번 바꿔도 오늘 회차가 둘이 되지 않음)")
        void success_inheritsNotYetEffectiveStart() {
            MedicationTime pending = new MedicationTime(mockSchedule, LocalTime.of(20, 0), NOW.toLocalDate().plusDays(1));
            org.springframework.test.util.ReflectionTestUtils.setField(pending, "medicationTimeId", 3L);
            when(medicationTimeRepository.findByIdAndMemberIdWithSchedule(3L, MEMBER_ID)).thenReturn(Optional.of(pending));
            when(medicationRecordRepository.existsByMedicationTime_MedicationTimeIdAndScheduledDate(3L, NOW.toLocalDate()))
                    .thenReturn(false);

            MedicationTimeResponse result = medicationTimeService.updateMedicationTime(
                    MEMBER_ID, 3L, new MedicationTimeUpdateRequest(LocalTime.of(21, 0)));

            assertThat(result.effectiveFrom()).isEqualTo(NOW.toLocalDate().plusDays(1));
        }

        @Test
        @DisplayName("같은 시각으로 바꾸면 아무것도 하지 않는다 (ID 그대로)")
        void sameTimeIsNoop() {
            MedicationTimeResponse result = medicationTimeService.updateMedicationTime(
                    MEMBER_ID, 1L, new MedicationTimeUpdateRequest(LocalTime.of(9, 0)));

            assertThat(result.medicationTimeId()).isEqualTo(1L);
            assertThat(oldTime.isDeleted()).isFalse();
            verify(medicationTimeRepository, never()).save(any());
        }

        @Test
        @DisplayName("실패: 존재하지 않는 시간 ID")
        void fail_timeNotFound() {
            // given
            Long timeId = 999L;
            MedicationTimeUpdateRequest request = new MedicationTimeUpdateRequest(LocalTime.of(14, 0));

            when(medicationTimeRepository.findByIdAndMemberIdWithSchedule(timeId, MEMBER_ID))
                    .thenReturn(Optional.empty());

            // when & then
            assertThatThrownBy(() -> medicationTimeService.updateMedicationTime(MEMBER_ID, timeId, request))
                    .isInstanceOf(MedicationTimeNotFoundException.class);
        }
    }

    @Nested
    @DisplayName("알림 시간 삭제 (soft delete)")
    class DeleteMedicationTime {

        @Test
        @DisplayName("성공: 행을 지우지 않는다. 오늘 기록이 없으면 오늘 회차부터 없음 (삭제 시각 = 오늘 04:00)")
        void success_softDelete() {
            // given
            Long timeId = 1L;
            MedicationTime time = new MedicationTime(mockSchedule, LocalTime.of(9, 0));
            when(medicationTimeRepository.findByIdAndMemberIdWithSchedule(timeId, MEMBER_ID)).thenReturn(Optional.of(time));

            // when
            medicationTimeService.deleteMedicationTime(MEMBER_ID, timeId);

            // then
            assertThat(time.isDeleted()).isTrue();
            assertThat(time.getDeletedAt()).isEqualTo(NOW.toLocalDate().atTime(4, 0));
            assertThat(time.isEndedWithRecord()).isFalse();
            assertThat(time.isDeletedAt(NOW.toLocalDate().minusDays(1).atTime(9, 0))).as("어제 회차는 그대로").isFalse();
            verify(medicationTimeRepository, never()).deleteById(any());
            verify(medicationTimeRepository, never()).delete(any());
        }

        @Test
        @DisplayName("오늘 이미 기록한 회차(예: 안 먹음)는 삭제해도 기록으로 남는다 - 시각은 오늘 04:00 에 끝남 (QA-019, D50)")
        void recordedTodayDoseSurvivesDelete() {
            MedicationTime time = new MedicationTime(mockSchedule, LocalTime.of(20, 0));
            org.springframework.test.util.ReflectionTestUtils.setField(time, "medicationTimeId", 1L);
            when(medicationTimeRepository.findByIdAndMemberIdWithSchedule(1L, MEMBER_ID)).thenReturn(Optional.of(time));
            when(medicationRecordRepository.existsByMedicationTime_MedicationTimeIdAndScheduledDate(1L, NOW.toLocalDate()))
                    .thenReturn(true);

            medicationTimeService.deleteMedicationTime(MEMBER_ID, 1L);

            // 오늘 04:00 에 끝남 - 오늘 20:00 회차는 기록이 있어서만 남는다 (취소하면 사라짐, UX D50). 실제 회차는 E2E 에서
            assertThat(time.getDeletedAt()).isEqualTo(NOW.toLocalDate().atTime(4, 0));
            assertThat(time.isEndedWithRecord()).as("기록이 있던 시각 - 취소 뒤 오늘 [되돌리기] 가능").isTrue();
        }

        @Test
        @DisplayName("실패: 존재하지 않는 시간 ID")
        void fail_timeNotFound() {
            // given
            Long timeId = 999L;
            when(medicationTimeRepository.findByIdAndMemberIdWithSchedule(timeId, MEMBER_ID)).thenReturn(Optional.empty());

            // when & then
            assertThatThrownBy(() -> medicationTimeService.deleteMedicationTime(MEMBER_ID, timeId))
                    .isInstanceOf(MedicationTimeNotFoundException.class);
        }

        @Test
        @DisplayName("실패: 이미 삭제된 시간은 404 (조회·수정·삭제 모두)")
        void fail_alreadyDeleted() {
            // given
            Long timeId = 1L;
            MedicationTime time = new MedicationTime(mockSchedule, LocalTime.of(9, 0));
            time.delete(NOW.minusDays(1));
            when(medicationTimeRepository.findByIdAndMemberIdWithSchedule(timeId, MEMBER_ID)).thenReturn(Optional.of(time));

            // when & then
            assertThatThrownBy(() -> medicationTimeService.deleteMedicationTime(MEMBER_ID, timeId))
                    .isInstanceOf(MedicationTimeNotFoundException.class);
            assertThatThrownBy(() -> medicationTimeService.getMedicationTime(MEMBER_ID, timeId))
                    .isInstanceOf(MedicationTimeNotFoundException.class);
            assertThatThrownBy(() -> medicationTimeService.updateMedicationTime(
                    MEMBER_ID, timeId, new MedicationTimeUpdateRequest(LocalTime.of(10, 0))))
                    .isInstanceOf(MedicationTimeNotFoundException.class);
            assertThat(time.getDeletedAt()).isEqualTo(NOW.minusDays(1));
        }
    }

    @Nested
    @DisplayName("회원 범위 조회 (다른 회원의 스케줄·시각은 없는 것과 같은 404)")
    class ScopedByMember {

        private static final Long OTHER_MEMBER_ID = 2L;

        @Test
        @DisplayName("시각 목록·추가: 다른 회원의 스케줄이면 SCHEDULE_NOT_FOUND, 시각을 만들지 않는다")
        void otherMembersSchedule() {
            when(medicationScheduleRepository.existsByMedicationScheduleIdAndMember_MemberId(1L, OTHER_MEMBER_ID))
                    .thenReturn(false);
            when(medicationScheduleRepository.findByIdAndMemberIdForUpdate(1L, OTHER_MEMBER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> medicationTimeService.getMedicationTimes(OTHER_MEMBER_ID, 1L))
                    .isInstanceOf(MedicationScheduleNotFoundException.class);
            assertThatThrownBy(() -> medicationTimeService.createMedicationTime(
                    OTHER_MEMBER_ID, 1L, new MedicationTimeCreateRequest(LocalTime.of(8, 0))))
                    .isInstanceOf(MedicationScheduleNotFoundException.class);
            verify(medicationTimeRepository, never()).save(any());
        }

        @Test
        @DisplayName("시각 수정·삭제: 다른 회원의 시각이면 TIME_NOT_FOUND, 시각을 끝내지 않는다")
        void otherMembersTime() {
            when(medicationTimeRepository.findByIdAndMemberIdWithSchedule(1L, OTHER_MEMBER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> medicationTimeService.updateMedicationTime(
                    OTHER_MEMBER_ID, 1L, new MedicationTimeUpdateRequest(LocalTime.of(10, 0))))
                    .isInstanceOf(MedicationTimeNotFoundException.class);
            assertThatThrownBy(() -> medicationTimeService.deleteMedicationTime(OTHER_MEMBER_ID, 1L))
                    .isInstanceOf(MedicationTimeNotFoundException.class);
            verify(medicationTimeRepository, never()).save(any());
            verifyNoInteractions(medicationRecordRepository);
        }
    }
}
