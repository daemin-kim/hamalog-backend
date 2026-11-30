package com.Hamalog.service.medication;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.medication.request.MedicationScheduleCreateRequest;
import com.Hamalog.dto.medication.request.MedicationScheduleUpdateRequest;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.medication.MedicationScheduleNotFoundException;
import com.Hamalog.exception.member.MemberNotFoundException;
import com.Hamalog.exception.validation.InvalidInputException;
import com.Hamalog.logging.SensitiveDataMasker;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.security.annotation.RequireResourceOwnership;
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
public class MedicationScheduleService {

    // 비즈니스 검증 상수
    private static final int MAX_PRESCRIPTION_DAYS = 365;
    /** 복용 시작일은 오늘(04:00 기준 논리적 날짜) 기준 앞뒤 1년 안 - 처방일수 최대 365일이라 1년보다 먼 과거는 이미 끝난 일정 */
    private static final int START_DATE_WINDOW_YEARS = 1;
    private static final int MAX_PER_DAY = 10;
    /**
     * 회원당 스케줄 수 상한 (복용을 끝낸 약 포함). 회차 계산이 스케줄 수에 비례하므로 묶는다 (DoS 방지, 예전에는 무제한).
     * 동시 등록이 겹치면 조금 넘을 수 있다 - 정확한 개수 제한이 아니라 폭주를 막는 상한이다.
     */
    static final int MAX_SCHEDULES_PER_MEMBER = 200;
    private static final int MIN_PAGE_SIZE = 1;
    private static final int MAX_PAGE_SIZE = 100;

    private final MemberRepository memberRepository;
    private final MedicationScheduleRepository medicationScheduleRepository;
    private final com.Hamalog.repository.medication.MedicationRecordRepository medicationRecordRepository;
    private final com.Hamalog.repository.sideEffect.SideEffectRecordRepository sideEffectRecordRepository;
    private final java.time.Clock clock;
    private final com.Hamalog.repository.medication.MedicationScheduleMedicationScheduleGroupRepository scheduleGroupLinkRepository;
    private final FileStorageService fileStorageService;

    @Transactional(readOnly = true)
    public List<MedicationSchedule> getMedicationSchedules(Long memberId) {
        // 회원 존재 여부 검증
        if (!memberRepository.existsById(memberId)) {
            throw new MemberNotFoundException();
        }
        return medicationScheduleRepository.findAllByMember_MemberId(memberId);
    }

    /**
     * 소유권 검증 전용. {@link RequireResourceOwnership} 이 붙지 않아야 한다 —
     * ResourceOwnershipAspect 가 이 메서드를 호출하므로, 어노테이션이 붙은 메서드를 부르면 무한 재귀가 된다.
     */
    @Transactional(readOnly = true)
    public boolean isOwnerOfSchedule(Long medicationScheduleId, String loginId) {
        if (medicationScheduleId == null || loginId == null) {
            return false;
        }
        return medicationScheduleRepository.findById(medicationScheduleId)
                .map(schedule -> schedule.getMember().getLoginId().equals(loginId))
                .orElse(false);
    }

    /**
     * 스케줄이 이 회원 것인지 (없는 스케줄이면 false). 컨트롤러가 회원 ID(@CurrentMemberId)로 직접 확인할 때 쓴다
     * (예: '기존 약에서 가져오기' 사진 복사 원본). {@link RequireResourceOwnership} 이 붙지 않아야 한다 (위와 같은 까닭).
     */
    @Transactional(readOnly = true)
    public boolean isOwnedByMember(Long medicationScheduleId, Long memberId) {
        if (medicationScheduleId == null || memberId == null) {
            return false;
        }
        return medicationScheduleRepository.findById(medicationScheduleId)
                .map(schedule -> memberId.equals(schedule.getMember().getMemberId()))
                .orElse(false);
    }

    @RequireResourceOwnership(
            resourceType = RequireResourceOwnership.ResourceType.MEDICATION_SCHEDULE,
            paramName = "medicationScheduleId",
            strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    @Transactional(readOnly = true)
    public MedicationSchedule getMedicationSchedule(Long medicationScheduleId) {
        if (medicationScheduleId == null || medicationScheduleId <= 0) {
            throw new InvalidInputException(ErrorCode.INVALID_PARAMETER);
        }
        return medicationScheduleRepository.findById(medicationScheduleId)
                .orElseThrow(MedicationScheduleNotFoundException::new);
    }

    /**
     * 회원의 복약 스케줄을 생성한다. imagePath 는 이미 저장된 이미지 파일 경로(없으면 null).
     *
     * @param memberId 스케줄을 가질 회원 (요청이면 인증 주체 {@code @CurrentMemberId})
     */
    @Transactional(rollbackFor = {Exception.class})
    public MedicationSchedule createMedicationSchedule(
            Long memberId,
            MedicationScheduleCreateRequest medicationScheduleCreateRequest,
            String imagePath
    ) {
        // 입력값 검증
        validateMedicationScheduleRequest(medicationScheduleCreateRequest);

        Member member = memberRepository.findById(memberId)
                .orElseThrow(MemberNotFoundException::new);
        if (medicationScheduleRepository.countByMember_MemberId(memberId) >= MAX_SCHEDULES_PER_MEMBER) {
            log.warn("스케줄 수 상한 - memberId: {}, max: {}", memberId, MAX_SCHEDULES_PER_MEMBER);
            throw new InvalidInputException(ErrorCode.TOO_MANY_MEDICATION_SCHEDULES);
        }

        // 비즈니스 로직 검증
        validateDateRange(medicationScheduleCreateRequest.prescriptionDate(), medicationScheduleCreateRequest.startOfAd());
        validateStartDateWindow(medicationScheduleCreateRequest.startOfAd());
        validatePrescriptionDays(medicationScheduleCreateRequest.prescriptionDays());
        validatePerDay(medicationScheduleCreateRequest.perDay());

        MedicationSchedule medicationSchedule = new MedicationSchedule(
                member,
                medicationScheduleCreateRequest.name(),
                medicationScheduleCreateRequest.hospitalName(),
                medicationScheduleCreateRequest.prescriptionDate(),
                medicationScheduleCreateRequest.memo(),
                medicationScheduleCreateRequest.startOfAd(),
                medicationScheduleCreateRequest.prescriptionDays(),
                medicationScheduleCreateRequest.perDay(),
                medicationScheduleCreateRequest.alarmType()
        );

        if (imagePath != null) {
            medicationSchedule.updateImagePath(imagePath);
        }
        // 등록 시각 (D44: 이 시각 전에 예정된 회차는 기록이 없으면 BEFORE_REGISTRATION) - 회차 계산과 같은 Clock
        medicationSchedule.registerAt(java.time.LocalDateTime.now(clock));

        return medicationScheduleRepository.save(medicationSchedule);
    }

    @RequireResourceOwnership(
            resourceType = RequireResourceOwnership.ResourceType.MEDICATION_SCHEDULE,
            paramName = "medicationScheduleId",
            strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    @Transactional(rollbackFor = {Exception.class})
    public MedicationSchedule updateMedicationSchedule(
            Long medicationScheduleId,
            MedicationScheduleUpdateRequest medicationSchedule
    ) {
        if (medicationScheduleId == null || medicationScheduleId <= 0) {
            throw new InvalidInputException(ErrorCode.INVALID_PARAMETER);
        }

        // 입력값 검증
        validateMedicationScheduleUpdateRequest(medicationSchedule);

        MedicationSchedule existingMedicationSchedule = getMedicationSchedule(medicationScheduleId);

        // 비즈니스 로직 검증
        validateDateRange(medicationSchedule.prescriptionDate(), medicationSchedule.startOfAd());
        // 시작일을 바꿀 때만 본다 - 1년 넘게 먹어 온 약의 이름·메모만 고칠 때 막지 않게
        if (!medicationSchedule.startOfAd().equals(existingMedicationSchedule.getStartOfAd())) {
            validateStartDateWindow(medicationSchedule.startOfAd());
        }
        validatePrescriptionDays(medicationSchedule.prescriptionDays());
        validatePerDay(medicationSchedule.perDay());

        existingMedicationSchedule.update(
                medicationSchedule.name(),
                medicationSchedule.hospitalName(),
                medicationSchedule.prescriptionDate(),
                medicationSchedule.memo(),
                medicationSchedule.startOfAd(),
                medicationSchedule.prescriptionDays(),
                medicationSchedule.perDay(),
                medicationSchedule.alarmType()
        );

        return medicationScheduleRepository.save(existingMedicationSchedule);
    }

    /**
     * 복용 중/복용 끝 상태 전환. '복용 끝내기'는 삭제가 아니라 비활성화라서 과거 기록과 통계가 보존된다.
     * 다시 복용하면 쉰 기간에는 회차가 없다 ({@link MedicationSchedule#resume} - 날이 바뀐 뒤면 시각이 새 ID 로 바뀐다).
     */
    @RequireResourceOwnership(
            resourceType = RequireResourceOwnership.ResourceType.MEDICATION_SCHEDULE,
            paramName = "medicationScheduleId",
            strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    @Transactional(rollbackFor = {Exception.class})
    public MedicationSchedule changeActive(Long medicationScheduleId, boolean active) {
        MedicationSchedule schedule = medicationScheduleRepository.findById(medicationScheduleId)
                .orElseThrow(MedicationScheduleNotFoundException::new);
        LocalDateTime now = LocalDateTime.now(clock);
        if (!active) {
            schedule.finish(now);
            return schedule;
        }
        LocalDateTime finishedAt = schedule.getFinishedAt();
        List<MedicationTime> resumed = schedule.resume(now, time ->
                medicationRecordRepository.existsByMedicationTime_MedicationTimeIdAndScheduledDate(
                        time.getMedicationTimeId(), DosePolicy.logicalDateOf(finishedAt)));
        if (!resumed.isEmpty()) {
            log.info("다시 복용 - scheduleId: {}, finishedAt: {}, 새 시각 {}개 (오늘부터)",
                    medicationScheduleId, finishedAt, resumed.size());
        }
        return schedule;
    }

    @RequireResourceOwnership(
            resourceType = RequireResourceOwnership.ResourceType.MEDICATION_SCHEDULE,
            paramName = "medicationScheduleId",
            strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    @Transactional(rollbackFor = {Exception.class})
    public void deleteMedicationSchedule(Long medicationScheduleId) {
        if (medicationScheduleId == null || medicationScheduleId <= 0) {
            throw new InvalidInputException(ErrorCode.INVALID_PARAMETER);
        }

        MedicationSchedule medicationSchedule = getMedicationSchedule(medicationScheduleId);

        String imagePath = medicationSchedule.getImagePath();

        Long scheduleId = medicationScheduleId;
        // 그룹 연결을 먼저 끊는다 (연결 행이 남아 있으면 FK 때문에 409 로 삭제가 실패했다)
        scheduleGroupLinkRepository.deleteByScheduleId(scheduleId);
        // 복용 기록은 함께 지우고(확인 문구 '이 약의 복용 기록도 함께 지워져요'), 증상 기록은 연결만 끊는다.
        // 운영 MySQL 은 FK 의 ON DELETE CASCADE / SET NULL 로 같은 결과지만, 로컬·테스트 스키마(Hibernate 생성)에는 없어
        // 기록이 있는 약을 지우면 medication_time 삭제가 FK 위반 500 이었다 (QA 라운드 3).
        medicationRecordRepository.deleteByScheduleIds(List.of(scheduleId));
        sideEffectRecordRepository.unlinkMedicationSchedule(scheduleId);
        medicationScheduleRepository.delete(medicationSchedule);
        // 약 사진(개인 건강 정보)도 지운다. 삭제가 커밋된 뒤에 (롤백되면 사진은 그대로)
        fileStorageService.deleteAfterCommit(imagePath);
    }

    // ========== Private Validation Methods ==========

    /**
     * 복약 스케줄 생성 요청 데이터 검증
     */
    private void validateMedicationScheduleRequest(MedicationScheduleCreateRequest request) {
        if (request == null) {
            throw new InvalidInputException(ErrorCode.BAD_REQUEST);
        }

        if (request.name() == null || request.name().trim().isEmpty()) {
            throw new InvalidInputException(ErrorCode.MISSING_REQUIRED_FIELD);
        }

        // 병원명·처방일은 선택값 (영양제·자가 복용 약 등록 허용). 복용 시작일만 필수.
        if (request.startOfAd() == null) {
            throw new InvalidInputException(ErrorCode.MISSING_REQUIRED_FIELD);
        }
    }

    /**
     * 복약 스케줄 수정 요청 데이터 검증
     */
    private void validateMedicationScheduleUpdateRequest(MedicationScheduleUpdateRequest request) {
        if (request == null) {
            throw new InvalidInputException(ErrorCode.BAD_REQUEST);
        }

        if (request.name() == null || request.name().trim().isEmpty()) {
            throw new InvalidInputException(ErrorCode.MISSING_REQUIRED_FIELD);
        }

        // 병원명·처방일은 선택값 (영양제·자가 복용 약 등록 허용). 복용 시작일만 필수.
        if (request.startOfAd() == null) {
            throw new InvalidInputException(ErrorCode.MISSING_REQUIRED_FIELD);
        }
    }

    /**
     * 날짜 범위 검증 - 시작일은 처방일 이후여야 함
     */
    private void validateDateRange(LocalDate prescriptionDate, LocalDate startOfAd) {
        if (prescriptionDate != null && startOfAd.isBefore(prescriptionDate)) {
            log.warn("Invalid date range: startOfAd {} is before prescriptionDate {}", startOfAd, prescriptionDate);
            throw new InvalidInputException(ErrorCode.INVALID_DATE_RANGE);
        }
    }

    /**
     * 복용 시작일 검증 - 오늘(04:00 기준 논리적 날짜)부터 앞뒤 1년 안이어야 함 (오타로 2062년·1962년 등 잘못 저장 방지)
     */
    private void validateStartDateWindow(LocalDate startOfAd) {
        LocalDate today = DosePolicy.logicalDateOf(LocalDateTime.now(clock));
        if (startOfAd.isBefore(today.minusYears(START_DATE_WINDOW_YEARS))
                || startOfAd.isAfter(today.plusYears(START_DATE_WINDOW_YEARS))) {
            log.warn("Start date {} is outside {} year(s) of today {}", startOfAd, START_DATE_WINDOW_YEARS, today);
            throw new InvalidInputException(ErrorCode.INVALID_START_DATE);
        }
    }

    /**
     * 처방 일수 검증 - 1~365일 (요청 DTO 의 @Min·@Max 와 같은 범위, 검증을 거치지 않은 호출 방어)
     */
    private void validatePrescriptionDays(Integer prescriptionDays) {
        if (prescriptionDays == null || prescriptionDays < 1) {
            log.warn("Invalid prescription days: {}", prescriptionDays);
            throw new InvalidInputException(ErrorCode.INVALID_PRESCRIPTION_DAYS);
        }

        if (prescriptionDays > MAX_PRESCRIPTION_DAYS) {
            log.warn("Prescription days {} exceeds maximum allowed ({})", prescriptionDays, MAX_PRESCRIPTION_DAYS);
            throw new InvalidInputException(ErrorCode.INVALID_PRESCRIPTION_DAYS);
        }
    }

    /**
     * 1일 복용 횟수 검증 - 1회 이상이어야 함
     */
    private void validatePerDay(Integer perDay) {
        if (perDay == null || perDay < 1) {
            log.warn("Invalid per day: {}", perDay);
            throw new InvalidInputException(ErrorCode.INVALID_PER_DAY);
        }

        if (perDay > MAX_PER_DAY) {
            log.warn("Per day {} exceeds maximum allowed ({})", perDay, MAX_PER_DAY);
            throw new InvalidInputException(ErrorCode.INVALID_PER_DAY);
        }
    }

    /**
     * 페이지네이션 파라미터 검증
     */
    private void validatePaginationParams(org.springframework.data.domain.Pageable pageable) {
        if (pageable.getPageNumber() < 0) {
            throw new InvalidInputException(ErrorCode.INVALID_PAGE_NUMBER);
        }

        if (pageable.getPageSize() < MIN_PAGE_SIZE || pageable.getPageSize() > MAX_PAGE_SIZE) {
            throw new InvalidInputException(ErrorCode.INVALID_PAGE_SIZE);
        }
    }

    /**
     * 약 이름으로 검색
     */
    @Transactional(readOnly = true)
    public org.springframework.data.domain.Page<MedicationSchedule> searchMedicationSchedules(
            Long memberId, String keyword, org.springframework.data.domain.Pageable pageable) {
        // 검색어(약 이름)는 건강 정보라 원문을 남기지 않는다
        log.debug("복약 스케줄 검색 - memberId: {}, keyword: {}",
                SensitiveDataMasker.maskUserId(memberId), SensitiveDataMasker.maskText(keyword));

        if (!memberRepository.existsById(memberId)) {
            throw new MemberNotFoundException();
        }

        validatePaginationParams(pageable);

        return medicationScheduleRepository.searchByName(memberId, keyword, pageable);
    }

    // ========== Image Management Methods ==========

    /**
     * 복약 스케줄 이미지 조회
     */
    @Transactional(readOnly = true)
    public String getScheduleImagePath(Long scheduleId) {
        MedicationSchedule schedule = getMedicationSchedule(scheduleId);
        return schedule.getImagePath();
    }

    /**
     * 복약 스케줄 사진 교체. 새 파일은 호출 전에 검증·저장돼 있어야 한다 (FileStorageService.save).
     * 이전 사진 파일은 DB 변경이 커밋된 뒤에 지운다 - 실패하면 DB 는 이전 사진을 그대로 가리키고 파일도 남는다.
     * (예전에는 이전 파일을 먼저 지우고 새 파일을 저장해, 새 파일 검증·저장이 실패하면 DB 가 지워진 파일을 가리켰다)
     */
    @Transactional(rollbackFor = {Exception.class})
    public MedicationSchedule updateScheduleImage(Long scheduleId, String imagePath) {
        MedicationSchedule schedule = getMedicationSchedule(scheduleId);
        String oldImagePath = schedule.getImagePath();
        schedule.updateImagePath(imagePath);
        MedicationSchedule saved = medicationScheduleRepository.save(schedule);
        if (oldImagePath != null && !oldImagePath.equals(imagePath)) {
            fileStorageService.deleteAfterCommit(oldImagePath);
        }
        return saved;
    }

    /**
     * 복약 스케줄 사진 삭제. 파일은 DB 변경이 커밋된 뒤에 지운다.
     */
    @Transactional(rollbackFor = {Exception.class})
    public MedicationSchedule removeScheduleImage(Long scheduleId) {
        MedicationSchedule schedule = getMedicationSchedule(scheduleId);
        String oldImagePath = schedule.getImagePath();
        schedule.removeImage();
        MedicationSchedule saved = medicationScheduleRepository.save(schedule);
        fileStorageService.deleteAfterCommit(oldImagePath);
        return saved;
    }

    /**
     * 필터링과 정렬을 지원하는 목록 조회
     */
    @Transactional(readOnly = true)
    public org.springframework.data.domain.Page<MedicationSchedule> getMedicationSchedulesWithFilter(
            Long memberId, Boolean active, org.springframework.data.domain.Pageable pageable) {

        if (!memberRepository.existsById(memberId)) {
            throw new MemberNotFoundException();
        }

        validatePaginationParams(pageable);

        if (active != null) {
            return medicationScheduleRepository.findByMember_MemberIdAndIsActive(memberId, active, pageable);
        }
        return medicationScheduleRepository.findByMember_MemberId(memberId, pageable);
    }
}
