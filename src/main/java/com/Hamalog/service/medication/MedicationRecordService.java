package com.Hamalog.service.medication;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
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
import com.Hamalog.security.annotation.RequireResourceOwnership;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class MedicationRecordService {

    private final MedicationRecordRepository medicationRecordRepository;
    private final MedicationScheduleRepository medicationScheduleRepository;
    private final MedicationTimeRepository medicationTimeRepository;
    private final MemberRepository memberRepository;
    private final Clock clock;

    public List<MedicationRecord> getMedicationRecords(Long medicationScheduleId) {
        if (medicationScheduleId == null || medicationScheduleId <= 0) {
            throw new InvalidInputException(ErrorCode.INVALID_PARAMETER);
        }

        // 복약 스케줄 존재 여부 검증
        if (!medicationScheduleRepository.existsById(medicationScheduleId)) {
            throw new MedicationScheduleNotFoundException();
        }

        return medicationRecordRepository.findAllByMedicationSchedule_MedicationScheduleId(medicationScheduleId);
    }

    @RequireResourceOwnership(
            resourceType = RequireResourceOwnership.ResourceType.MEDICATION_RECORD,
            paramName = "medicationRecordId",
            strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    public MedicationRecord getMedicationRecord(
            Long medicationRecordId
    ) {
        if (medicationRecordId == null || medicationRecordId <= 0) {
            throw new InvalidInputException(ErrorCode.INVALID_PARAMETER);
        }

        return medicationRecordRepository.findById(medicationRecordId)
                .orElseThrow(MedicationRecordNotFoundException::new);
    }

    @Transactional(rollbackFor = {Exception.class})
    public MedicationRecord createMedicationRecord(
            MedicationRecordCreateRequest medicationRecordCreateRequest
    ) {
        MedicationRecord medicationRecord = buildValidatedRecord(medicationRecordCreateRequest);
        return medicationRecordRepository.save(medicationRecord);
    }

    @RequireResourceOwnership(
            resourceType = RequireResourceOwnership.ResourceType.MEDICATION_RECORD,
            paramName = "medicationRecordId",
            strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    @Transactional(rollbackFor = {Exception.class})
    public MedicationRecord updateMedicationRecord(
            Long medicationRecordId,
            MedicationRecordUpdateRequest medicationRecordUpdateRequest
    ) {
        if (medicationRecordId == null || medicationRecordId <= 0) {
            throw new InvalidInputException(ErrorCode.INVALID_PARAMETER);
        }

        // 입력값 검증
        validateMedicationRecordUpdateRequest(medicationRecordUpdateRequest);

        MedicationRecord medicationRecord = medicationRecordRepository.findById(medicationRecordId)
                .orElseThrow(MedicationRecordNotFoundException::new);

        // 복용 시간 검증
        if (medicationRecordUpdateRequest.isTakeMedication() && medicationRecordUpdateRequest.realTakeTime() != null) {
            validateRealTakeTime(medicationRecordUpdateRequest.realTakeTime(), LocalDateTime.now(clock));
        }

        medicationRecord.update(
                medicationRecordUpdateRequest.isTakeMedication(),
                medicationRecordUpdateRequest.realTakeTime()
        );

        return medicationRecordRepository.save(medicationRecord);
    }

    @RequireResourceOwnership(
            resourceType = RequireResourceOwnership.ResourceType.MEDICATION_RECORD,
            paramName = "medicationRecordId",
            strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    @Transactional(rollbackFor = {Exception.class})
    public void deleteMedicationRecord(Long medicationRecordId) {
        if (medicationRecordId == null || medicationRecordId <= 0) {
            throw new InvalidInputException(ErrorCode.INVALID_PARAMETER);
        }

        MedicationRecord medicationRecord = medicationRecordRepository.findById(medicationRecordId)
                .orElseThrow(MedicationRecordNotFoundException::new);
        medicationRecordRepository.delete(medicationRecord);
    }
    
    /** 일괄 API 소유권 확인: 스케줄이 이 회원 것인지 (없는 스케줄이면 false) */
    public boolean isScheduleOwnedBy(Long medicationScheduleId, Long memberId) {
        if (medicationScheduleId == null || memberId == null) {
            return false;
        }
        return medicationScheduleRepository.findById(medicationScheduleId)
                .map(schedule -> memberId.equals(schedule.getMember().getMemberId()))
                .orElse(false);
    }

    /** 일괄 API 소유권 확인: 기록이 이 회원 것인지 (없는 기록이면 false) */
    public boolean isRecordOwnedBy(Long medicationRecordId, Long memberId) {
        if (medicationRecordId == null || memberId == null) {
            return false;
        }
        return medicationRecordRepository.findById(medicationRecordId)
                .map(record -> memberId.equals(record.getMedicationSchedule().getMember().getMemberId()))
                .orElse(false);
    }

    /** {@link com.Hamalog.security.aspect.ResourceOwnershipAspect} 의 단건 기록 소유권 검사 (로그인 ID 기준) */
    public boolean isOwnerOfRecord(Long medicationRecordId, String loginId) {
        if (medicationRecordId == null || loginId == null) {
            return false;
        }
        return medicationRecordRepository.findById(medicationRecordId)
                .map(record -> record.getMedicationSchedule().getMember().getLoginId().equals(loginId))
                .orElse(false);
    }

    // ========== Private Validation Methods ==========

    /**
     * 복약 기록 생성 요청 데이터 검증
     */
    private void validateMedicationRecordCreateRequest(MedicationRecordCreateRequest request) {
        if (request == null) {
            throw new InvalidInputException(ErrorCode.BAD_REQUEST);
        }

        if (request.medicationScheduleId() == null || request.medicationScheduleId() <= 0) {
            throw new InvalidInputException(ErrorCode.INVALID_PARAMETER);
        }

        if (request.medicationTimeId() == null || request.medicationTimeId() <= 0) {
            throw new InvalidInputException(ErrorCode.INVALID_PARAMETER);
        }

        if (request.isTakeMedication() == null) {
            throw new InvalidInputException(ErrorCode.MISSING_REQUIRED_FIELD);
        }
    }

    /**
     * 복약 기록 수정 요청 데이터 검증
     */
    private void validateMedicationRecordUpdateRequest(MedicationRecordUpdateRequest request) {
        if (request == null) {
            throw new InvalidInputException(ErrorCode.BAD_REQUEST);
        }

        if (request.isTakeMedication() == null) {
            throw new InvalidInputException(ErrorCode.MISSING_REQUIRED_FIELD);
        }
    }

    /**
     * MedicationTime이 해당 MedicationSchedule에 속하는지 검증
     */
    private void validateMedicationTimeBelongsToSchedule(MedicationTime medicationTime, MedicationSchedule medicationSchedule) {
        if (!medicationTime.getMedicationSchedule().getMedicationScheduleId()
                .equals(medicationSchedule.getMedicationScheduleId())) {
            log.warn("MedicationTime {} does not belong to MedicationSchedule {}",
                    medicationTime.getMedicationTimeId(),
                    medicationSchedule.getMedicationScheduleId());
            throw new InvalidInputException(ErrorCode.INVALID_MEDICATION_SCHEDULE);
        }
    }

    /**
     * 실제 복용 시간 검증 - 미래 시간은 불가
     */
    private void validateRealTakeTime(LocalDateTime realTakeTime, LocalDateTime now) {
        if (realTakeTime.isAfter(now)) {
            log.warn("Real take time {} is in the future", realTakeTime);
            throw new InvalidInputException(ErrorCode.INVALID_DATE_RANGE);
        }
    }

    /**
     * 복용 회차 날짜 결정: 요청값 → 실제 복용 시간의 논리적 날짜 → 오늘(논리적 날짜) 순
     */
    private LocalDate resolveScheduledDate(MedicationRecordCreateRequest request, LocalDateTime now) {
        if (request.scheduledDate() != null) {
            return request.scheduledDate();
        }
        if (request.realTakeTime() != null) {
            return DosePolicy.logicalDateOf(request.realTakeTime());
        }
        return DosePolicy.logicalDateOf(now);
    }

    /**
     * 복용 회차 날짜 검증 - 오늘(논리적 날짜)보다 미래는 불가
     */
    private void validateScheduledDate(LocalDate scheduledDate, LocalDateTime now) {
        if (scheduledDate.isAfter(DosePolicy.logicalDateOf(now))) {
            log.warn("Scheduled date {} is in the future", scheduledDate);
            throw new InvalidInputException(ErrorCode.INVALID_PARAMETER);
        }
    }

    /**
     * 삭제된 복용 시간은 삭제 전에 예정됐던 회차만 기록할 수 있다
     */
    private void validateTimeNotDeleted(MedicationTime medicationTime, LocalDate scheduledDate) {
        if (medicationTime.isDeleted()
                && medicationTime.isDeletedAt(DosePolicy.plannedAt(scheduledDate, medicationTime.getTakeTime()))) {
            throw new MedicationTimeNotFoundException();
        }
    }

    /**
     * 회차 조회(/medication-doses)와 같은 규칙으로 그 날짜에 회차가 있어야 한다 - 복약 기간 밖, 복용을 끝낸 뒤,
     * 나중에 추가한 시각의 적용일 전 기록은 400 INVALID_DOSE_DATE (예전에는 저장돼 누적 횟수·연속 기록에 섞였다)
     */
    private void validateDoseExists(MedicationSchedule schedule, MedicationTime time, LocalDate scheduledDate) {
        if (!schedule.hasDose(time, scheduledDate)) {
            log.warn("회차가 없는 날짜 기록 시도 - scheduleId: {}, timeId: {}, scheduledDate: {}",
                    schedule.getMedicationScheduleId(), time.getMedicationTimeId(), scheduledDate);
            throw new InvalidInputException(ErrorCode.INVALID_DOSE_DATE);
        }
    }

    /**
     * 같은 복용 회차(복약 시간 + 날짜)에 기록이 이미 있으면 409
     */
    private void validateNotDuplicated(MedicationTime medicationTime, LocalDate scheduledDate) {
        if (medicationRecordRepository.existsByMedicationTime_MedicationTimeIdAndScheduledDate(
                medicationTime.getMedicationTimeId(), scheduledDate)) {
            log.warn("Medication record already exists - timeId: {}, scheduledDate: {}",
                    medicationTime.getMedicationTimeId(), scheduledDate);
            throw new DuplicateMedicationRecordException();
        }
    }

    /**
     * 생성 요청을 검증하고 저장 전 엔티티를 만든다 (단건·일괄 생성 공통 규칙)
     */
    private MedicationRecord buildValidatedRecord(MedicationRecordCreateRequest request) {
        validateMedicationRecordCreateRequest(request);

        MedicationSchedule medicationSchedule = medicationScheduleRepository.findById(request.medicationScheduleId())
                .orElseThrow(MedicationScheduleNotFoundException::new);

        MedicationTime medicationTime = medicationTimeRepository.findById(request.medicationTimeId())
                .orElseThrow(MedicationTimeNotFoundException::new);

        // 비즈니스 로직 검증: MedicationTime이 해당 MedicationSchedule에 속하는지 확인
        validateMedicationTimeBelongsToSchedule(medicationTime, medicationSchedule);

        LocalDateTime now = LocalDateTime.now(clock);

        // 복용 시간 검증
        if (request.isTakeMedication() && request.realTakeTime() != null) {
            validateRealTakeTime(request.realTakeTime(), now);
        }

        LocalDate scheduledDate = resolveScheduledDate(request, now);
        validateScheduledDate(scheduledDate, now);
        validateTimeNotDeleted(medicationTime, scheduledDate);
        validateDoseExists(medicationSchedule, medicationTime, scheduledDate);
        validateNotDuplicated(medicationTime, scheduledDate);

        return new MedicationRecord(
                medicationSchedule,
                medicationTime,
                scheduledDate,
                request.isTakeMedication(),
                request.realTakeTime()
        );
    }

    // ========== Batch Methods ==========

    /**
     * 복약 기록 일괄 생성 (단건 생성과 같은 검증 규칙, 하나라도 실패하면 전체 롤백)
     */
    @Transactional(rollbackFor = {Exception.class})
    public List<MedicationRecord> createMedicationRecordsBatch(List<MedicationRecordCreateRequest> requests) {
        return requests.stream()
                .map(request -> medicationRecordRepository.save(buildValidatedRecord(request)))
                .toList();
    }

    /**
     * 복약 기록 일괄 수정
     */
    @Transactional(rollbackFor = {Exception.class})
    public List<MedicationRecord> updateMedicationRecordsBatch(
            List<com.Hamalog.dto.medication.request.MedicationRecordBatchUpdateItem> items
    ) {
        return items.stream()
                .map(item -> {
                    MedicationRecord record = medicationRecordRepository.findById(item.medicationRecordId())
                            .orElseThrow(MedicationRecordNotFoundException::new);

                    if (item.isTakeMedication() != null) {
                        record.update(item.isTakeMedication(), item.realTakeTime());
                    }

                    return medicationRecordRepository.save(record);
                })
                .toList();
    }
}
