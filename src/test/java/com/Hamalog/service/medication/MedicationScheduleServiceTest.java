package com.Hamalog.service.medication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.mockito.Mockito.lenient;

import com.Hamalog.domain.medication.AlarmType;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.medication.request.MedicationScheduleCreateRequest;
import com.Hamalog.dto.medication.request.MedicationScheduleUpdateRequest;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.medication.MedicationScheduleNotFoundException;
import com.Hamalog.exception.member.MemberNotFoundException;
import com.Hamalog.exception.validation.InvalidInputException;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.repository.member.MemberRepository;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("MedicationScheduleService Tests")
class MedicationScheduleServiceTest {

    private static final Long MEMBER_ID = 1L;

    @Mock
    private MemberRepository memberRepository;
    
    @Mock
    private MedicationScheduleRepository medicationScheduleRepository;
    
    @Mock
    private com.Hamalog.repository.medication.MedicationScheduleMedicationScheduleGroupRepository scheduleGroupLinkRepository;

    @Mock
    private com.Hamalog.repository.medication.MedicationRecordRepository medicationRecordRepository;

    @Mock
    private com.Hamalog.repository.sideEffect.SideEffectRecordRepository sideEffectRecordRepository;

    @Mock
    private FileStorageService fileStorageService;

    @org.mockito.Spy
    private java.time.Clock clock = java.time.Clock.fixed(
            java.time.Instant.parse("2026-11-29T03:00:00Z"), java.time.ZoneId.of("Asia/Seoul"));

    @InjectMocks
    private MedicationScheduleService medicationScheduleService;

    private Member mockMember;
    private MedicationSchedule mockSchedule;
    private MedicationScheduleCreateRequest createRequest;
    private MedicationScheduleUpdateRequest updateRequest;

    @BeforeEach
    void setUp() {
        // Create mock member
        mockMember = mock(Member.class);
        lenient().when(mockMember.getMemberId()).thenReturn(1L);
        lenient().when(mockMember.getLoginId()).thenReturn("testUser");

        // Create mock schedule
        mockSchedule = mock(MedicationSchedule.class);
        lenient().when(mockSchedule.getMedicationScheduleId()).thenReturn(1L);
        lenient().when(mockSchedule.getMember()).thenReturn(mockMember);
        lenient().when(mockSchedule.getName()).thenReturn("Test Medicine");
        lenient().when(mockSchedule.getHospitalName()).thenReturn("Test Hospital");
        lenient().when(mockSchedule.getPrescriptionDate()).thenReturn(LocalDate.of(2024, 1, 1));
        lenient().when(mockSchedule.getMemo()).thenReturn("Test memo");
        lenient().when(mockSchedule.getStartOfAd()).thenReturn(LocalDate.of(2024, 1, 1));
        lenient().when(mockSchedule.getPrescriptionDays()).thenReturn(30);
        lenient().when(mockSchedule.getPerDay()).thenReturn(3);
        lenient().when(mockSchedule.getAlarmType()).thenReturn(AlarmType.SOUND);

        // Create request objects
        createRequest = new MedicationScheduleCreateRequest(
                "Test Medicine",
                "Test Hospital",
                LocalDate.of(2026, 11, 1), // prescriptionDate
                "Test memo",
                LocalDate.of(2026, 11, 1), // startOfAd
                30, // prescriptionDays
                3, // perDay
                AlarmType.SOUND // alarmType
        );

        updateRequest = new MedicationScheduleUpdateRequest(
                "Updated Medicine",
                "Updated Hospital",
                LocalDate.of(2026, 11, 15),
                "Updated memo",
                LocalDate.of(2026, 11, 15),
                45,
                2,
                AlarmType.SOUND
        );
    }

    @Test
    @DisplayName("Should get medication schedules by member ID")
    void getMedicationSchedules_WithValidMemberId_ShouldReturnSchedules() {
        // given
        Long memberId = 1L;
        List<MedicationSchedule> expectedSchedules = Arrays.asList(mockSchedule);
        when(memberRepository.existsById(memberId)).thenReturn(true);
        when(medicationScheduleRepository.findAllByMember_MemberId(memberId))
                .thenReturn(expectedSchedules);

        // when
        List<MedicationSchedule> result = medicationScheduleService.getMedicationSchedules(memberId);

        // then
        assertThat(result).isEqualTo(expectedSchedules);
        verify(memberRepository).existsById(memberId);
        verify(medicationScheduleRepository).findAllByMember_MemberId(memberId);
    }

    @Test
    @DisplayName("Should get medication schedule by ID")
    void getMedicationSchedule_WithValidId_ShouldReturnSchedule() {
        // given
        Long scheduleId = 1L;
        when(medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(scheduleId, MEMBER_ID)).thenReturn(Optional.of(mockSchedule));

        // when
        MedicationSchedule result = medicationScheduleService.getMedicationSchedule(MEMBER_ID, scheduleId);

        // then
        assertThat(result).isEqualTo(mockSchedule);
        verify(medicationScheduleRepository).findByMedicationScheduleIdAndMember_MemberId(scheduleId, MEMBER_ID);
    }

    @Test
    @DisplayName("Should throw exception when medication schedule not found")
    void getMedicationSchedule_WithInvalidId_ShouldThrowException() {
        // given
        Long scheduleId = 999L;
        when(medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(scheduleId, MEMBER_ID)).thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> medicationScheduleService.getMedicationSchedule(MEMBER_ID, scheduleId))
                .isInstanceOf(MedicationScheduleNotFoundException.class);
        
        verify(medicationScheduleRepository).findByMedicationScheduleIdAndMember_MemberId(scheduleId, MEMBER_ID);
    }

    @Test
    @DisplayName("Should create medication schedule successfully")
    void createMedicationSchedule_WithValidRequest_ShouldCreate() {
        // given
        when(memberRepository.findById(1L)).thenReturn(Optional.of(mockMember));
        when(medicationScheduleRepository.save(any(MedicationSchedule.class))).thenReturn(mockSchedule);

        // when
        MedicationSchedule result = medicationScheduleService.createMedicationSchedule(1L, createRequest, null);

        // then
        assertThat(result).isEqualTo(mockSchedule);
        verify(memberRepository).findById(1L);
        verify(medicationScheduleRepository).save(any(MedicationSchedule.class));
    }

    @Test
    @DisplayName("등록: 회원의 스케줄이 이미 200개면 400 TOO_MANY_MEDICATION_SCHEDULES (복용을 끝낸 약 포함)")
    void createMedicationSchedule_TooMany() {
        when(memberRepository.findById(1L)).thenReturn(Optional.of(mockMember));
        when(medicationScheduleRepository.countByMember_MemberId(1L)).thenReturn(200L);

        assertThatThrownBy(() -> medicationScheduleService.createMedicationSchedule(1L, createRequest, null))
                .isInstanceOf(InvalidInputException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.TOO_MANY_MEDICATION_SCHEDULES);
        verify(medicationScheduleRepository, never()).save(any(MedicationSchedule.class));
    }

    @Test
    @DisplayName("등록: 인자로 받은 회원(토큰)의 스케줄로 만든다 (요청 본문에는 회원 ID 가 없다)")
    void createMedicationSchedule_UsesGivenMember() {
        // given
        MedicationScheduleCreateRequest request = new MedicationScheduleCreateRequest(
                "Test Medicine", null, null, null, createRequest.startOfAd(), 30, 3, AlarmType.SOUND);
        when(memberRepository.findById(5L)).thenReturn(Optional.of(mockMember));
        when(medicationScheduleRepository.save(any(MedicationSchedule.class))).thenAnswer(inv -> inv.getArgument(0));

        // when
        MedicationSchedule result = medicationScheduleService.createMedicationSchedule(5L, request, null);

        // then
        assertThat(result.getMember()).isSameAs(mockMember);
        verify(memberRepository).findById(5L);
    }

    @Nested
    @DisplayName("입력 범위 (시작일 오늘 기준 ±1년, 처방일수 1~365)")
    class InputBounds {

        private MedicationScheduleCreateRequest startingOn(LocalDate startOfAd, int prescriptionDays) {
            return new MedicationScheduleCreateRequest(
                    "Test Medicine", null, null, null, startOfAd, prescriptionDays, 1, AlarmType.SOUND);
        }

        private MedicationScheduleUpdateRequest updateStartingOn(LocalDate startOfAd) {
            return new MedicationScheduleUpdateRequest(
                    "Updated Medicine", null, null, null, startOfAd, 30, 2, AlarmType.SOUND);
        }

        @Test
        @DisplayName("성공: 시작일이 오늘(2026-11-29) 기준 딱 1년 전·1년 뒤면 만든다")
        void startDateAtWindowEdges() {
            when(memberRepository.findById(1L)).thenReturn(Optional.of(mockMember));
            when(medicationScheduleRepository.save(any(MedicationSchedule.class))).thenAnswer(inv -> inv.getArgument(0));

            medicationScheduleService.createMedicationSchedule(1L, startingOn(LocalDate.of(2025, 11, 29), 365), null);
            medicationScheduleService.createMedicationSchedule(1L, startingOn(LocalDate.of(2027, 11, 29), 1), null);

            verify(medicationScheduleRepository, times(2)).save(any(MedicationSchedule.class));
        }

        @Test
        @DisplayName("실패: 시작일이 1년보다 전이거나 뒤면 400 INVALID_START_DATE, 저장하지 않는다")
        void startDateOutsideWindow() {
            when(memberRepository.findById(1L)).thenReturn(Optional.of(mockMember));

            for (LocalDate startOfAd : List.of(LocalDate.of(2025, 11, 28), LocalDate.of(2027, 11, 30),
                    LocalDate.of(1962, 1, 1), LocalDate.of(2062, 1, 1))) {
                assertThatThrownBy(() -> medicationScheduleService.createMedicationSchedule(1L, startingOn(startOfAd, 7), null))
                        .as(startOfAd.toString())
                        .isInstanceOf(InvalidInputException.class)
                        .extracting("errorCode").isEqualTo(ErrorCode.INVALID_START_DATE);
            }
            verify(medicationScheduleRepository, never()).save(any());
        }

        @Test
        @DisplayName("실패: 처방일수 366 은 400 INVALID_PRESCRIPTION_DAYS (검증을 거치지 않은 호출도 막는다)")
        void prescriptionDaysOverMax() {
            when(memberRepository.findById(1L)).thenReturn(Optional.of(mockMember));

            assertThatThrownBy(() -> medicationScheduleService.createMedicationSchedule(
                    1L, startingOn(LocalDate.of(2026, 11, 29), 366), null))
                    .isInstanceOf(InvalidInputException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_PRESCRIPTION_DAYS);
        }

        @Test
        @DisplayName("수정: 시작일을 그대로 두면 1년 넘게 지난 시작일이어도 고칠 수 있다 (이름·메모 수정)")
        void updateKeepsOldStartDate() {
            // mockSchedule 의 시작일은 2024-01-01 (오늘 기준 1년보다 전)
            when(medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(1L, MEMBER_ID)).thenReturn(Optional.of(mockSchedule));
            when(medicationScheduleRepository.save(mockSchedule)).thenReturn(mockSchedule);

            medicationScheduleService.updateMedicationSchedule(MEMBER_ID, 1L, updateStartingOn(LocalDate.of(2024, 1, 1)));

            verify(medicationScheduleRepository).save(mockSchedule);
        }

        @Test
        @DisplayName("수정 실패: 시작일을 1년 밖으로 바꾸면 400 INVALID_START_DATE")
        void updateMovesStartDateOutsideWindow() {
            when(medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(1L, MEMBER_ID)).thenReturn(Optional.of(mockSchedule));

            assertThatThrownBy(() -> medicationScheduleService.updateMedicationSchedule(
                    MEMBER_ID, 1L, updateStartingOn(LocalDate.of(2024, 2, 1))))
                    .isInstanceOf(InvalidInputException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_START_DATE);
            verify(medicationScheduleRepository, never()).save(any());
        }
    }

    @Test
    @DisplayName("Should throw exception when member not found during creation")
    void createMedicationSchedule_WithInvalidMemberId_ShouldThrowException() {
        // given
        when(memberRepository.findById(1L)).thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> medicationScheduleService.createMedicationSchedule(1L, createRequest, null))
                .isInstanceOf(MemberNotFoundException.class);

        verify(memberRepository).findById(1L);
        verify(medicationScheduleRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should update medication schedule successfully")
    void updateMedicationSchedule_WithValidRequest_ShouldUpdate() {
        // given
        Long scheduleId = 1L;
        when(medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(scheduleId, MEMBER_ID)).thenReturn(Optional.of(mockSchedule));
        when(medicationScheduleRepository.save(mockSchedule)).thenReturn(mockSchedule);

        // when
        MedicationSchedule result = medicationScheduleService.updateMedicationSchedule(MEMBER_ID, scheduleId, updateRequest);

        // then
        assertThat(result).isEqualTo(mockSchedule);
        verify(medicationScheduleRepository).findByMedicationScheduleIdAndMember_MemberId(scheduleId, MEMBER_ID);
        verify(mockSchedule).update(
                updateRequest.name(),
                updateRequest.hospitalName(),
                updateRequest.prescriptionDate(),
                updateRequest.memo(),
                updateRequest.startOfAd(),
                updateRequest.prescriptionDays(),
                updateRequest.perDay(),
                updateRequest.alarmType()
        );
        verify(medicationScheduleRepository).save(mockSchedule);
    }

    @Test
    @DisplayName("Should throw exception when updating non-existent schedule")
    void updateMedicationSchedule_WithInvalidId_ShouldThrowException() {
        // given
        Long scheduleId = 999L;
        when(medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(scheduleId, MEMBER_ID)).thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> medicationScheduleService.updateMedicationSchedule(MEMBER_ID, scheduleId, updateRequest))
                .isInstanceOf(MedicationScheduleNotFoundException.class);
        
        verify(medicationScheduleRepository).findByMedicationScheduleIdAndMember_MemberId(scheduleId, MEMBER_ID);
        verify(medicationScheduleRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should delete medication schedule successfully")
    void deleteMedicationSchedule_WithValidId_ShouldDelete() {
        // given
        Long scheduleId = 1L;
        when(medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(scheduleId, MEMBER_ID)).thenReturn(Optional.of(mockSchedule));

        // when
        medicationScheduleService.deleteMedicationSchedule(MEMBER_ID, scheduleId);

        // then: 복용 기록 삭제·증상 연결 끊기 → 스케줄 삭제 순서
        verify(medicationScheduleRepository).findByMedicationScheduleIdAndMember_MemberId(scheduleId, MEMBER_ID);
        org.mockito.InOrder order = inOrder(medicationRecordRepository, sideEffectRecordRepository, medicationScheduleRepository);
        order.verify(medicationRecordRepository).deleteByScheduleIds(java.util.List.of(scheduleId));
        order.verify(sideEffectRecordRepository).unlinkMedicationSchedule(scheduleId);
        order.verify(medicationScheduleRepository).delete(mockSchedule);
    }

    @Test
    @DisplayName("스케줄을 지우면 약 사진 파일도 커밋 후 지운다 (개인정보, 예전에는 디스크에 남음)")
    void deleteMedicationSchedule_DeletesImageAfterCommit() {
        when(medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(1L, MEMBER_ID)).thenReturn(Optional.of(mockSchedule));
        when(mockSchedule.getImagePath()).thenReturn("pill.png");

        medicationScheduleService.deleteMedicationSchedule(MEMBER_ID, 1L);

        org.mockito.InOrder order = inOrder(medicationScheduleRepository, fileStorageService);
        order.verify(medicationScheduleRepository).delete(mockSchedule);
        order.verify(fileStorageService).deleteAfterCommit("pill.png");
        verify(fileStorageService, never()).delete(any());
    }

    @Test
    @DisplayName("사진 교체: 새 파일을 저장해 DB 를 바꾸고(커밋 안 되면 새 파일 정리), 이전 파일은 커밋 후 지운다 (바로 지우지 않음)")
    void updateScheduleImage_DeletesOldFileAfterCommit() {
        MedicationSchedule schedule = new MedicationSchedule(mockMember, "혈압약", null, null, null,
                java.time.LocalDate.of(2026, 11, 1), 30, 1, AlarmType.SOUND);
        schedule.updateImagePath("old.png");
        org.springframework.web.multipart.MultipartFile image = mock(org.springframework.web.multipart.MultipartFile.class);
        when(medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(1L, MEMBER_ID)).thenReturn(Optional.of(schedule));
        when(fileStorageService.save(image)).thenReturn("new.png");
        when(medicationScheduleRepository.save(schedule)).thenReturn(schedule);

        MedicationSchedule updated = medicationScheduleService.updateScheduleImage(MEMBER_ID, 1L, image);

        assertThat(updated.getImagePath()).isEqualTo("new.png");
        verify(fileStorageService).deleteUnlessCommitted("new.png");
        verify(fileStorageService).deleteAfterCommit("old.png");
        verify(fileStorageService, never()).delete(any());
    }

    @Test
    @DisplayName("사진 교체: 없거나 다른 회원의 스케줄이면 SCHEDULE_NOT_FOUND 이고 사진 파일을 만들지 않는다 (소유권 먼저)")
    void updateScheduleImage_NotOwned_DoesNotSaveFile() {
        org.springframework.web.multipart.MultipartFile image = mock(org.springframework.web.multipart.MultipartFile.class);
        when(medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(1L, MEMBER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> medicationScheduleService.updateScheduleImage(MEMBER_ID, 1L, image))
                .isInstanceOf(MedicationScheduleNotFoundException.class);
        verify(fileStorageService, never()).save(any());
    }

    @Test
    @DisplayName("수정: 없거나 다른 회원의 스케줄이면 본문이 잘못돼도 400 이 아니라 SCHEDULE_NOT_FOUND (소유권 먼저)")
    void updateMedicationSchedule_NotOwned_BeforeValidation() {
        when(medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(1L, MEMBER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> medicationScheduleService.updateMedicationSchedule(MEMBER_ID, 1L, null))
                .isInstanceOf(MedicationScheduleNotFoundException.class);
    }

    @Test
    @DisplayName("복용 끝내기: 없거나 다른 회원의 스케줄이면 SCHEDULE_NOT_FOUND")
    void changeActive_NotOwned() {
        when(medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(1L, MEMBER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> medicationScheduleService.changeActive(MEMBER_ID, 1L, false))
                .isInstanceOf(MedicationScheduleNotFoundException.class);
    }

    @Test
    @DisplayName("사진 파일 이름: 회원 범위로 찾고, 없거나 다른 회원의 스케줄이면 SCHEDULE_NOT_FOUND")
    void getScheduleImagePath_ScopedByMember() {
        when(mockSchedule.getImagePath()).thenReturn("pill.png");
        when(medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(1L, MEMBER_ID)).thenReturn(Optional.of(mockSchedule));
        when(medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(2L, MEMBER_ID)).thenReturn(Optional.empty());

        assertThat(medicationScheduleService.getScheduleImagePath(MEMBER_ID, 1L)).isEqualTo("pill.png");
        assertThatThrownBy(() -> medicationScheduleService.getScheduleImagePath(MEMBER_ID, 2L))
                .isInstanceOf(MedicationScheduleNotFoundException.class);
    }

    @Test
    @DisplayName("사진 삭제: DB 에서 빼고 파일은 커밋 후 지운다")
    void removeScheduleImage_DeletesFileAfterCommit() {
        MedicationSchedule schedule = new MedicationSchedule(mockMember, "혈압약", null, null, null,
                java.time.LocalDate.of(2026, 11, 1), 30, 1, AlarmType.SOUND);
        schedule.updateImagePath("old.png");
        when(medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(1L, MEMBER_ID)).thenReturn(Optional.of(schedule));
        when(medicationScheduleRepository.save(schedule)).thenReturn(schedule);

        medicationScheduleService.removeScheduleImage(MEMBER_ID, 1L);

        assertThat(schedule.hasImage()).isFalse();
        verify(fileStorageService).deleteAfterCommit("old.png");
    }

    @Test
    @DisplayName("Should throw exception when deleting non-existent schedule")
    void deleteMedicationSchedule_WithInvalidId_ShouldThrowException() {
        // given
        Long scheduleId = 999L;
        when(medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(scheduleId, MEMBER_ID)).thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> medicationScheduleService.deleteMedicationSchedule(MEMBER_ID, scheduleId))
                .isInstanceOf(MedicationScheduleNotFoundException.class);
        
        verify(medicationScheduleRepository).findByMedicationScheduleIdAndMember_MemberId(scheduleId, MEMBER_ID);
        verify(medicationScheduleRepository, never()).delete(any());
    }
}