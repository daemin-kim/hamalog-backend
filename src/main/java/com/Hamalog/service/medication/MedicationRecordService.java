package com.Hamalog.service.medication;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.dto.medication.request.MedicationRecordBatchUpdateItem;
import com.Hamalog.dto.medication.request.MedicationRecordCreateRequest;
import com.Hamalog.dto.medication.request.MedicationRecordUpdateRequest;
import com.Hamalog.exception.CustomException;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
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

    /**
     * 회원 스케줄의 복약 기록 목록 (없거나 남의 스케줄이면 SCHEDULE_NOT_FOUND)
     */
    public List<MedicationRecord> getMedicationRecords(Long memberId, Long medicationScheduleId) {
        if (!medicationScheduleRepository.existsByMedicationScheduleIdAndMember_MemberId(medicationScheduleId, memberId)) {
            throw new MedicationScheduleNotFoundException();
        }

        return medicationRecordRepository.findAllByMedicationSchedule_MedicationScheduleId(medicationScheduleId);
    }

    /**
     * 회원의 복약 기록 (없거나 남의 기록이면 RECORD_NOT_FOUND)
     */
    public MedicationRecord getMedicationRecord(Long memberId, Long medicationRecordId) {
        return findOwnedRecord(memberId, medicationRecordId);
    }

    /**
     * 복약 기록 생성. 스케줄 소유권을 다른 검증보다 먼저 본다 - 남의 스케줄이면 본문의 다른 값이 잘못돼도 404.
     *
     * @throws CustomException BAD_REQUEST(스케줄 ID 없음), SCHEDULE_NOT_FOUND(없거나 남의 스케줄)
     */
    @Transactional(rollbackFor = {Exception.class})
    public MedicationRecord createMedicationRecord(
            Long memberId,
            MedicationRecordCreateRequest medicationRecordCreateRequest
    ) {
        if (medicationRecordCreateRequest == null || medicationRecordCreateRequest.medicationScheduleId() == null) {
            throw new CustomException(ErrorCode.BAD_REQUEST);
        }
        MedicationSchedule medicationSchedule = medicationScheduleRepository
                .findByMedicationScheduleIdAndMember_MemberId(medicationRecordCreateRequest.medicationScheduleId(), memberId)
                .orElseThrow(MedicationScheduleNotFoundException::new);
        MedicationRecord medicationRecord = buildValidatedRecord(medicationRecordCreateRequest, medicationSchedule);
        return medicationRecordRepository.save(medicationRecord);
    }

    @Transactional(rollbackFor = {Exception.class})
    public MedicationRecord updateMedicationRecord(
            Long memberId,
            Long medicationRecordId,
            MedicationRecordUpdateRequest medicationRecordUpdateRequest
    ) {
        // 소유권 먼저 - 남의 기록이면 본문이 잘못돼도 400 이 아니라 404
        MedicationRecord medicationRecord = findOwnedRecord(memberId, medicationRecordId);

        // 입력값 검증
        validateMedicationRecordUpdateRequest(medicationRecordUpdateRequest);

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

    @Transactional(rollbackFor = {Exception.class})
    public void deleteMedicationRecord(Long memberId, Long medicationRecordId) {
        MedicationRecord medicationRecord = findOwnedRecord(memberId, medicationRecordId);
        medicationRecordRepository.delete(medicationRecord);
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

    // ========== 회원 범위 조회 ==========

    /** 없거나 남의 기록이면 RECORD_NOT_FOUND (쿼리 1번) */
    private MedicationRecord findOwnedRecord(Long memberId, Long medicationRecordId) {
        return medicationRecordRepository
                .findByMedicationRecordIdAndMedicationSchedule_Member_MemberId(medicationRecordId, memberId)
                .orElseThrow(MedicationRecordNotFoundException::new);
    }

    /**
     * 일괄 생성 대상 스케줄을 한 번에 (쿼리 1번). 하나라도 없거나(ID 가 비어도) 남의 것이면 아무것도 만들기 전에 SCHEDULE_NOT_FOUND.
     */
    private Map<Long, MedicationSchedule> findOwnedSchedules(Long memberId, List<MedicationRecordCreateRequest> requests) {
        Set<Long> scheduleIds = new HashSet<>();
        for (MedicationRecordCreateRequest request : requests) {
            if (request.medicationScheduleId() == null) {
                throw new MedicationScheduleNotFoundException();
            }
            scheduleIds.add(request.medicationScheduleId());
        }
        Map<Long, MedicationSchedule> schedules = medicationScheduleRepository
                .findAllByMedicationScheduleIdInAndMember_MemberId(scheduleIds, memberId).stream()
                .collect(Collectors.toMap(MedicationSchedule::getMedicationScheduleId, Function.identity()));
        if (schedules.size() != scheduleIds.size()) {
            throw new MedicationScheduleNotFoundException();
        }
        return schedules;
    }

    /**
     * 일괄 수정 대상 기록을 한 번에 (쿼리 1번). 하나라도 없거나 남의 것이면 아무것도 고치기 전에 RECORD_NOT_FOUND.
     */
    private Map<Long, MedicationRecord> findOwnedRecords(Long memberId, List<MedicationRecordBatchUpdateItem> items) {
        Set<Long> recordIds = new HashSet<>();
        for (MedicationRecordBatchUpdateItem item : items) {
            if (item.medicationRecordId() == null) {
                throw new MedicationRecordNotFoundException();
            }
            recordIds.add(item.medicationRecordId());
        }
        Map<Long, MedicationRecord> records = medicationRecordRepository
                .findAllByMedicationRecordIdInAndMedicationSchedule_Member_MemberId(recordIds, memberId).stream()
                .collect(Collectors.toMap(MedicationRecord::getMedicationRecordId, Function.identity()));
        if (records.size() != recordIds.size()) {
            throw new MedicationRecordNotFoundException();
        }
        return records;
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
     * 생성 요청을 검증하고 저장 전 엔티티를 만든다 (단건·일괄 생성 공통 규칙). 스케줄은 이미 회원 범위로 찾은 것.
     */
    private MedicationRecord buildValidatedRecord(MedicationRecordCreateRequest request, MedicationSchedule medicationSchedule) {
        validateMedicationRecordCreateRequest(request);

        // 그 스케줄의 시각만 (없거나 다른 스케줄의 시각이면 같은 404 - 다른 회원의 시각 ID 가 있는지 400/404 차이로 알 수 없게)
        MedicationTime medicationTime = medicationTimeRepository
                .findByMedicationTimeIdAndMedicationSchedule_MedicationScheduleId(
                        request.medicationTimeId(), medicationSchedule.getMedicationScheduleId())
                .orElseThrow(MedicationTimeNotFoundException::new);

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
     * 복약 기록 일괄 생성 (단건 생성과 같은 검증 규칙, 하나라도 실패하면 전체 롤백).
     * 대상 스케줄이 모두 이 회원 것인지 먼저 본다 - 하나라도 없거나 남의 것이면 SCHEDULE_NOT_FOUND.
     */
    @Transactional(rollbackFor = {Exception.class})
    public List<MedicationRecord> createMedicationRecordsBatch(Long memberId, List<MedicationRecordCreateRequest> requests) {
        Map<Long, MedicationSchedule> schedules = findOwnedSchedules(memberId, requests);
        return requests.stream()
                .map(request -> medicationRecordRepository.save(
                        buildValidatedRecord(request, schedules.get(request.medicationScheduleId()))))
                .toList();
    }

    /**
     * 복약 기록 일괄 수정 (단건 수정과 같은 검증, 하나라도 실패하면 전체 롤백).
     * 대상 기록이 모두 이 회원 것인지 먼저 본다 - 하나라도 없거나 남의 것이면 RECORD_NOT_FOUND.
     */
    @Transactional(rollbackFor = {Exception.class})
    public List<MedicationRecord> updateMedicationRecordsBatch(Long memberId, List<MedicationRecordBatchUpdateItem> items) {
        Map<Long, MedicationRecord> records = findOwnedRecords(memberId, items);
        return items.stream()
                .map(item -> {
                    MedicationRecord record = records.get(item.medicationRecordId());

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
