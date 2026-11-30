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

        // PUT /medication-doses 와 같은 규칙: 미래 복용 시각 400, 기록 가능 기간·회차가 있는 기록만 고친다
        LocalDateTime now = LocalDateTime.now(clock);
        validateRealTakeTime(medicationRecordUpdateRequest.realTakeTime(), now);
        validateEditableRecord(medicationRecord, now);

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
     * MedicationTime이 해당 MedicationSchedule에 속하는지 검증 (아니면 404 TIME_NOT_FOUND)
     */
    private void validateMedicationTimeBelongsToSchedule(MedicationTime medicationTime, MedicationSchedule medicationSchedule) {
        if (!medicationTime.getMedicationSchedule().getMedicationScheduleId()
                .equals(medicationSchedule.getMedicationScheduleId())) {
            log.warn("MedicationTime {} does not belong to MedicationSchedule {}",
                    medicationTime.getMedicationTimeId(),
                    medicationSchedule.getMedicationScheduleId());
            // 없는 시각과 같은 404 (다른 회원의 시각 ID 가 있는지 400/404 차이로 알 수 없게)
            throw new MedicationTimeNotFoundException();
        }
    }

    /**
     * 실제 복용 시간 검증 - 미래 시간은 400 INVALID_PARAMETER (PUT /medication-doses 의 takenAt 과 같음)
     */
    private void validateRealTakeTime(LocalDateTime realTakeTime, LocalDateTime now) {
        if (realTakeTime != null && realTakeTime.isAfter(now)) {
            log.warn("Real take time {} is in the future", realTakeTime);
            throw new InvalidInputException(ErrorCode.INVALID_PARAMETER);
        }
    }

    /**
     * 고칠 수 있는 기록인지 - 회차 날짜가 기록 가능 기간(오늘 포함 7일) 안이고 그 회차가 있어야 한다 (PUT /medication-doses 와 같은 규칙).
     * 날짜를 모르는 예전 기록(V6 전)은 회차가 없어 고칠 수 없다.
     */
    private void validateEditableRecord(MedicationRecord record, LocalDateTime now) {
        LocalDate scheduledDate = record.getScheduledDate();
        if (scheduledDate == null) {
            throw new InvalidInputException(ErrorCode.INVALID_DOSE_DATE);
        }
        validateRecordableDose(record.getMedicationSchedule(), record.getMedicationTime(), scheduledDate, true, now);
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
     * PUT /medication-doses 와 같은 기록 규칙 ({@link MedicationDoseCommandService}):
     * <ul>
     *   <li>오늘(04:00 기준) 포함 7일 전보다 오래된 회차 날짜는 400 INVALID_DOSE_DATE (UX D8 - 예전에는 이 API 만 기간 제한이 없었다)</li>
     *   <li>그 회차 전에 삭제된 복용 시각은 404</li>
     *   <li>회차 조회와 같은 규칙으로 회차가 있어야 한다 - 복약 기간 밖, 복용을 끝낸 뒤(끝낸 날 제외, R4-008),
     *       나중에 추가한 시각의 적용일 전은 400 INVALID_DOSE_DATE</li>
     * </ul>
     *
     * @param recorded 이미 있는 기록을 고치는 것인지 (복용을 끝내기 전에 미리 기록한 회차, R4-001)
     */
    private void validateRecordableDose(MedicationSchedule schedule, MedicationTime time, LocalDate scheduledDate,
                                        boolean recorded, LocalDateTime now) {
        LocalDate today = DosePolicy.logicalDateOf(now);
        if (scheduledDate.isAfter(today)
                || scheduledDate.isBefore(today.minusDays(MedicationDoseCommandService.MAX_BACKFILL_DAYS))) {
            log.warn("기록할 수 없는 회차 날짜 - scheduleId: {}, scheduledDate: {}, today: {}",
                    schedule.getMedicationScheduleId(), scheduledDate, today);
            throw new InvalidInputException(ErrorCode.INVALID_DOSE_DATE);
        }
        if (time.isDeleted() && time.isDeletedAt(DosePolicy.plannedAt(scheduledDate, time.getTakeTime()))) {
            throw new MedicationTimeNotFoundException();
        }
        if (!schedule.acceptsRecord(time, scheduledDate, recorded, today)) {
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
        validateRealTakeTime(request.realTakeTime(), now);

        LocalDate scheduledDate = resolveScheduledDate(request, now);
        validateScheduledDate(scheduledDate, now);
        validateRecordableDose(medicationSchedule, medicationTime, scheduledDate, false, now);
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
     * 복약 기록 일괄 수정 (단건 수정과 같은 검증, 하나라도 실패하면 전체 롤백)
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
                        LocalDateTime now = LocalDateTime.now(clock);
                        validateRealTakeTime(item.realTakeTime(), now);
                        validateEditableRecord(record, now);
                        record.update(item.isTakeMedication(), item.realTakeTime());
                    }

                    return medicationRecordRepository.save(record);
                })
                .toList();
    }
}
