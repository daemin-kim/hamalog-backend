package com.Hamalog.service.medication;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.dto.medication.request.MedicationTimeCreateRequest;
import com.Hamalog.dto.medication.request.MedicationTimeUpdateRequest;
import com.Hamalog.dto.medication.response.MedicationTimeResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.medication.MedicationScheduleNotFoundException;
import com.Hamalog.exception.medication.MedicationTimeNotFoundException;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.repository.medication.MedicationTimeRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class MedicationTimeService {

    private final MedicationTimeRepository medicationTimeRepository;
    private final MedicationScheduleRepository medicationScheduleRepository;
    private final MedicationRecordRepository medicationRecordRepository;
    private final Clock clock;

    /**
     * 스케줄 하나의 복용 중(삭제 안 된) 시각 상한. 1일 복용 횟수 상한(10)의 두 배 - 앱은 시각을 바꿀 때 새 시각을 먼저 더하고
     * 옛 시각을 지우므로(중간에 실패해도 0개가 되지 않게) 잠깐 perDay 보다 많아진다. 시각 수만큼 회차 계산이 늘어나므로 묶는다
     * (예전에는 무제한이라 시각 125개도 201 이었다).
     */
    static final int MAX_ACTIVE_TIMES_PER_SCHEDULE = 20;

    /**
     * 회원 스케줄의 알림 시간 목록 조회 (없거나 남의 스케줄이면 SCHEDULE_NOT_FOUND)
     */
    public List<MedicationTimeResponse> getMedicationTimes(Long memberId, Long scheduleId) {
        log.info("복약 알림 시간 목록 조회 - scheduleId: {}", scheduleId);

        if (!medicationScheduleRepository.existsByMedicationScheduleIdAndMember_MemberId(scheduleId, memberId)) {
            throw new MedicationScheduleNotFoundException();
        }

        // 삭제(soft delete)된 복용 시간은 목록에서 제외
        List<MedicationTime> times = medicationTimeRepository
                .findByMedicationSchedule_MedicationScheduleIdAndDeletedAtIsNullOrderByTakeTimeAsc(scheduleId);

        return times.stream()
                .map(MedicationTimeResponse::from)
                .collect(Collectors.toList());
    }

    /**
     * 회원의 알림 시간 단건 조회 (없거나·삭제됐거나·남의 시각이면 TIME_NOT_FOUND)
     */
    public MedicationTimeResponse getMedicationTime(Long memberId, Long timeId) {
        log.info("복약 알림 시간 조회 - timeId: {}", timeId);

        MedicationTime time = findActiveTime(memberId, timeId);

        return MedicationTimeResponse.from(time);
    }

    /**
     * 알림 시간 추가.
     *
     * <ul>
     *   <li>스케줄을 만든 날(논리적 날짜)에 추가한 시각은 처음부터 있던 시각 = 적용일 null (복용 시작일부터).
     *       나중에 시작일을 앞당겨도 그 날짜들에 회차가 생긴다 (예전에는 그때의 시작일을 적용일로 저장해 앞당긴 날짜의 회차가 없었다)</li>
     *   <li>그 뒤에 추가한 시각은 추가한 날부터 (지난 날짜에 놓친 회차가 생기지 않게)</li>
     *   <li>오늘 지우거나 바꾼 같은 시각을 다시 넣으면 그 시각이 오늘 남긴 회차와 겹치지 않게 미룬다 ({@link #reAddedEffectiveFrom})</li>
     * </ul>
     *
     * @throws com.Hamalog.exception.CustomException DUPLICATE_MEDICATION_TIME(409) 이미 같은 시각이 있음,
     *                                               TOO_MANY_MEDICATION_TIMES(400) 시각 {@value #MAX_ACTIVE_TIMES_PER_SCHEDULE}개 초과
     */
    @Transactional(rollbackFor = {Exception.class})
    public MedicationTimeResponse createMedicationTime(Long memberId, Long scheduleId, MedicationTimeCreateRequest request) {
        log.info("복약 알림 시간 생성 - scheduleId: {}, time: {}", scheduleId, request.takeTime());

        // 같은 스케줄의 시각 추가·수정을 차례로 (개수 상한·중복 확인이 동시 요청에도 맞게). 없거나 남의 스케줄이면 404
        MedicationSchedule schedule = medicationScheduleRepository.findByIdAndMemberIdForUpdate(scheduleId, memberId)
                .orElseThrow(MedicationScheduleNotFoundException::new);
        validateTakeTime(schedule, request.takeTime(), null);

        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = DosePolicy.logicalDateOf(now);
        LocalDate effectiveFrom = later(isRegistrationDay(schedule, today) ? null : today,
                reAddedEffectiveFrom(schedule, request.takeTime(), today));
        // 생긴 시각 (D44: 이 시각 전에 예정된 회차는 기록이 없으면 BEFORE_REGISTRATION)
        MedicationTime time = new MedicationTime(schedule, request.takeTime(), effectiveFrom, now);
        MedicationTime savedTime = medicationTimeRepository.save(time);

        log.info("복약 알림 시간 생성 완료 - timeId: {}, effectiveFrom: {}", savedTime.getMedicationTimeId(), effectiveFrom);
        return MedicationTimeResponse.from(savedTime);
    }

    /**
     * 알림 시간 수정 = 옛 시각을 끝내고(soft delete) 새 시각을 만든다. 응답의 medicationTimeId 는 새 시각 ID 다.
     *
     * <p>예전에는 take_time 을 그 자리에서 바꿔, 지난 회차의 예정 시각과 늦게 먹음 판정까지 바뀌었다 (기록이 다시 쓰임).
     * 이제 옛 시각의 회차는 {@link #retire} 규칙대로 남고, 새 시각은 변경 당일 옛 시각에 기록이 있으면 다음 논리일부터,
     * 없으면 당일부터 적용된다 (같은 날 회차가 둘이 되지 않게). 옛 시각이 아직 적용 전이면(오늘 이미 한 번 바꿔 내일부터인 시각)
     * 그 적용일을 이어받는다 - 08:00 을 기록한 날 20:00 → 21:00 으로 두 번 바꾸면 21:00 도 내일부터다
     * (예전에는 두 번째 수정이 오늘부터라 오늘 회차가 08:00·21:00 둘이었다). 같은 시각으로 바꾸면 아무것도 하지 않는다.
     *
     * @throws com.Hamalog.exception.CustomException DUPLICATE_MEDICATION_TIME(409) 바꿀 시각이 이미 다른 시각으로 있음
     */
    @Transactional(rollbackFor = {Exception.class})
    public MedicationTimeResponse updateMedicationTime(Long memberId, Long timeId, MedicationTimeUpdateRequest request) {
        log.info("복약 알림 시간 수정 - timeId: {}, newTime: {}", timeId, request.takeTime());

        MedicationTime oldTime = findActiveTime(memberId, timeId);
        if (oldTime.getTakeTime().equals(request.takeTime())) {
            return MedicationTimeResponse.from(oldTime);
        }
        MedicationSchedule schedule = medicationScheduleRepository
                .findByIdAndMemberIdForUpdate(oldTime.getMedicationSchedule().getMedicationScheduleId(), memberId)
                .orElseThrow(MedicationScheduleNotFoundException::new);
        validateTakeTime(schedule, request.takeTime(), oldTime);

        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = DosePolicy.logicalDateOf(now);
        // 등록한 날 기록 없는 시각을 바꾸면 처음부터 새 시각이던 것으로 (지난 날짜에도 새 시각, 옛 시각은 없음)
        boolean erased = eraseOnRegistrationDay(schedule, oldTime, today);
        boolean recordedToday = !erased && retire(oldTime, today);
        LocalDate base = erased
                ? oldTime.getEffectiveFrom()
                : later(recordedToday ? today.plusDays(1) : today, oldTime.getEffectiveFrom());
        // 바꾼 시각(새 값)이 오늘 지우거나 바꾼 같은 시각이면 그 시각이 오늘 남긴 회차와 겹치지 않게 미룬다 - 추가와 같은 규칙
        // (리뷰: 08:00 기록 → 08:00 삭제 → 20:00 을 08:00 으로 수정하면 오늘 08:00 회차가 둘이 됐다)
        LocalDate effectiveFrom = later(base, reAddedEffectiveFrom(schedule, request.takeTime(), today));
        MedicationTime newTime = medicationTimeRepository.save(new MedicationTime(
                schedule, request.takeTime(), effectiveFrom, now));

        log.info("복약 알림 시간 수정 완료 - oldTimeId: {}, newTimeId: {}, effectiveFrom: {}",
                timeId, newTime.getMedicationTimeId(), effectiveFrom);
        return MedicationTimeResponse.from(newTime);
    }

    /**
     * 알림 시간 삭제 (soft delete)
     * 행을 지우면 FK(ON DELETE CASCADE)로 과거 복약 기록까지 사라지므로 삭제 시각만 남긴다.
     * 삭제한 논리일 전 회차·기록·통계는 그대로, 삭제한 날은 기록이 있는 회차만 남는다 ({@link #retire}).
     */
    @Transactional(rollbackFor = {Exception.class})
    public void deleteMedicationTime(Long memberId, Long timeId) {
        log.info("복약 알림 시간 삭제 - timeId: {}", timeId);

        MedicationTime time = findActiveTime(memberId, timeId);
        LocalDate today = DosePolicy.logicalDateOf(LocalDateTime.now(clock));
        if (!eraseOnRegistrationDay(time.getMedicationSchedule(), time, today)) {
            retire(time, today);
        }

        log.info("복약 알림 시간 삭제 완료 - timeId: {}", timeId);
    }

    /**
     * 복용 시각 끝내기 (삭제·수정 공통). 회차가 사라지기 시작하는 시점을 deleted_at 에 남긴다.
     * <ul>
     *   <li>변경한 논리일(04:00 기준) 전 회차는 그대로 (기록이 없으면 놓침 그대로)</li>
     *   <li>변경한 날 회차는 기록이 있을 때만 남는다 (deleted_at = 그날 04:00, 기록을 취소하면 사라짐 - UX D50)</li>
     *   <li>그때 기록이 있었는지를 ended_with_record 에 남긴다 - 그 기록을 취소한 뒤 그날 안의 [되돌리기]는 이 시각만 받는다
     *       (기록이 없던 시각은 받지 않는다 - 같은 시각을 다시 넣거나 다른 시각으로 바꾼 뒤 옛 시각이 기록돼 회차가 둘이 됐다, 리뷰 M1)</li>
     * </ul>
     * 예전에는 삭제한 순간을 deleted_at 에 넣어, 그날 이미 '안 먹음' 등으로 기록한 회차도 예정 시각이 지나지 않았으면 사라지고
     * 이미 지난 기록 없는 회차는 남아 같은 날 회차가 겹쳤다 (QA-019: 복용률 75% → 100%).
     *
     * @return 변경한 날 회차에 기록이 있었는지
     */
    private boolean retire(MedicationTime time, LocalDate today) {
        boolean recordedToday = medicationRecordRepository
                .existsByMedicationTime_MedicationTimeIdAndScheduledDate(time.getMedicationTimeId(), today);
        // 언제나 오늘 04:00 - 오늘 회차는 기록이 있을 때만 남는다 (MedicationSchedule#hasDose). 기록을 취소하면 회차도 사라지고
        // (놓침으로 남지 않음), 그날 안에는 기록이 있던 시각만 다시 기록을 받는다 ([되돌리기], acceptsRecord) - UX D50.
        // 예전에는 기록이 있으면 내일 04:00 이라 그 뒤 기록을 취소하면 지운 시각의 오늘 회차가 MISSED 로 남았다 (리뷰)
        time.retire(today.atTime(DosePolicy.DAY_START), recordedToday);
        return recordedToday;
    }

    /**
     * 스케줄을 등록한 날, 기록이 하나도 없는 시각을 지우거나 바꾸면 처음부터 없던 시각으로 본다 - 그날 넣은 시각을
     * 시작일부터 있던 시각으로 보는 것(적용일 null, V36)과 짝이다 (UX D49). 예전에는 시작일이 과거인 약을 등록한 날 08:00 → 09:00 으로
     * 바꾸면 지난 날짜에는 옛 08:00 이 등록 전 회차로 남고(소급 기록도 08:00 으로), 지운 시각도 지난 날짜에 보였다 (리뷰).
     * 기록이 하나라도 있으면 {@link #retire} 규칙 그대로 (기록 보존).
     *
     * @return 지웠는지 (deleted_at = {@link MedicationTime#ERASED_AT} → 시작일을 앞당겨도 회차가 하나도 없음)
     */
    private boolean eraseOnRegistrationDay(MedicationSchedule schedule, MedicationTime time, LocalDate today) {
        if (!isRegistrationDay(schedule, today)
                || medicationRecordRepository.existsByMedicationTime_MedicationTimeId(time.getMedicationTimeId())) {
            return false;
        }
        time.erase();
        return true;
    }

    /**
     * 회원의 삭제되지 않은 알림 시간 조회 - 없거나·삭제됐거나·남의 시각이면 모두 TIME_NOT_FOUND (쿼리 1번)
     */
    private MedicationTime findActiveTime(Long memberId, Long timeId) {
        return medicationTimeRepository.findByIdAndMemberIdWithSchedule(timeId, memberId)
                .filter(time -> !time.isDeleted())
                .orElseThrow(MedicationTimeNotFoundException::new);
    }

    /**
     * 스케줄을 만든 날(논리적 날짜)인지 - 그날 추가한 시각은 처음부터 있던 시각으로 본다 (적용일 null)
     */
    private static boolean isRegistrationDay(MedicationSchedule schedule, LocalDate today) {
        LocalDateTime createdAt = schedule.getCreatedAt();
        return createdAt != null && !today.isAfter(DosePolicy.logicalDateOf(createdAt));
    }

    /**
     * 지우거나 바꾼 같은 시각을 다시 넣을 때의 가장 이른 적용일 (없으면 null) - 같은 시각의 회차가 하루에 둘이 되지 않게.
     * <ul>
     *   <li>지운 시각이 회차를 가질 수 있는 마지막 날(지운 날은 그 전 예정이거나 기록이 있을 때) 다음 날부터.
     *       오늘 기록한 08:00 을 지우고 다시 넣으면 내일부터. 등록한 날(적용일 null)에도 지난 날짜에 회차를 남긴 같은 시각이 있으면
     *       그 뒤부터 (리뷰: 소급 기록한 08:00 을 지우고 08:00 을 다시 넣으면 지난 날짜에 08:00 이 둘이었다)</li>
     *   <li>아직 적용 전이던 시각이면 그 적용일부터 (오늘 이미 다른 시각으로 먹은 약)</li>
     *   <li>처음부터 없던 시각(D49 erase)은 회차가 없어 겹치지 않는다</li>
     * </ul>
     */
    private LocalDate reAddedEffectiveFrom(MedicationSchedule schedule, LocalTime takeTime, LocalDate today) {
        LocalDate effectiveFrom = null;
        for (MedicationTime retired : schedule.getMedicationTimes()) {
            if (!retired.isDeleted() || !retired.getTakeTime().equals(takeTime)) {
                continue;
            }
            if (retired.getEffectiveFrom() != null && retired.getEffectiveFrom().isAfter(today)) {
                effectiveFrom = later(effectiveFrom, retired.getEffectiveFrom()); // 아직 적용 전이던 시각
            }
            if (retired.isErased()) {
                continue;
            }
            LocalDate lastDay = DosePolicy.logicalDateOf(retired.getDeletedAt());
            boolean doseOnLastDay = !retired.isDeletedAt(DosePolicy.plannedAt(lastDay, takeTime))
                    || medicationRecordRepository.existsByMedicationTime_MedicationTimeIdAndScheduledDate(
                            retired.getMedicationTimeId(), lastDay);
            LocalDate lastDoseDay = doseOnLastDay ? lastDay : lastDay.minusDays(1);
            if (retired.getEffectiveFrom() == null || !retired.getEffectiveFrom().isAfter(lastDoseDay)) {
                effectiveFrom = later(effectiveFrom, lastDoseDay.plusDays(1)); // 회차를 남긴 시각
            }
        }
        return effectiveFrom;
    }

    /**
     * 새 시각 검증: 복용 중인 시각과 같은 시각은 409, 복용 중인 시각이 {@value #MAX_ACTIVE_TIMES_PER_SCHEDULE}개면 400 (추가만).
     *
     * @param replacing 수정이면 바뀌는 옛 시각 (개수에서 빠짐), 추가면 null
     */
    private static void validateTakeTime(MedicationSchedule schedule, LocalTime takeTime, MedicationTime replacing) {
        List<MedicationTime> active = schedule.getMedicationTimes().stream()
                .filter(time -> !time.isDeleted() && time != replacing)
                .toList();
        if (active.stream().anyMatch(time -> time.getTakeTime().equals(takeTime))) {
            throw new CustomException(ErrorCode.DUPLICATE_MEDICATION_TIME);
        }
        if (replacing == null && active.size() >= MAX_ACTIVE_TIMES_PER_SCHEDULE) {
            throw new CustomException(ErrorCode.TOO_MANY_MEDICATION_TIMES);
        }
    }

    /** 늦은 날짜 (null 은 '처음부터'라 가장 이르다) */
    private static LocalDate later(LocalDate a, LocalDate b) {
        if (a == null) {
            return b;
        }
        return b == null || !b.isAfter(a) ? a : b;
    }
}
