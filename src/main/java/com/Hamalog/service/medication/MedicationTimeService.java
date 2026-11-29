package com.Hamalog.service.medication;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.dto.medication.request.MedicationTimeCreateRequest;
import com.Hamalog.dto.medication.request.MedicationTimeUpdateRequest;
import com.Hamalog.dto.medication.response.MedicationTimeResponse;
import com.Hamalog.exception.medication.MedicationScheduleNotFoundException;
import com.Hamalog.exception.medication.MedicationTimeNotFoundException;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.repository.medication.MedicationTimeRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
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
     * 스케줄별 알림 시간 목록 조회
     */
    public List<MedicationTimeResponse> getMedicationTimes(Long scheduleId) {
        log.info("복약 알림 시간 목록 조회 - scheduleId: {}", scheduleId);

        if (!medicationScheduleRepository.existsById(scheduleId)) {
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
     * 알림 시간 단건 조회
     */
    public MedicationTimeResponse getMedicationTime(Long timeId) {
        log.info("복약 알림 시간 조회 - timeId: {}", timeId);

        MedicationTime time = findActiveTime(timeId);

        return MedicationTimeResponse.from(time);
    }

    /**
     * 알림 시간 추가
     */
    @Transactional(rollbackFor = {Exception.class})
    public MedicationTimeResponse createMedicationTime(Long scheduleId, MedicationTimeCreateRequest request) {
        log.info("복약 알림 시간 생성 - scheduleId: {}, time: {}", scheduleId, request.takeTime());

        MedicationSchedule schedule = medicationScheduleRepository.findById(scheduleId)
                .orElseThrow(MedicationScheduleNotFoundException::new);

        // 생긴 시각 (D44: 이 시각 전에 예정된 회차는 기록이 없으면 BEFORE_REGISTRATION)
        MedicationTime time = new MedicationTime(
                schedule, request.takeTime(), resolveEffectiveFrom(schedule), LocalDateTime.now(clock));
        MedicationTime savedTime = medicationTimeRepository.save(time);

        log.info("복약 알림 시간 생성 완료 - timeId: {}", savedTime.getMedicationTimeId());
        return MedicationTimeResponse.from(savedTime);
    }

    /**
     * 알림 시간 수정 = 옛 시각을 끝내고(soft delete) 새 시각을 만든다. 응답의 medicationTimeId 는 새 시각 ID 다.
     *
     * <p>예전에는 take_time 을 그 자리에서 바꿔, 지난 회차의 예정 시각과 늦게 먹음 판정까지 바뀌었다 (기록이 다시 쓰임).
     * 이제 옛 시각의 회차는 {@link #retire} 규칙대로 남고, 새 시각은 변경 당일 옛 시각에 기록이 있으면 다음 논리일부터,
     * 없으면 당일부터 적용된다 (같은 날 회차가 둘이 되지 않게). 같은 시각으로 바꾸면 아무것도 하지 않는다.
     */
    @Transactional(rollbackFor = {Exception.class})
    public MedicationTimeResponse updateMedicationTime(Long timeId, MedicationTimeUpdateRequest request) {
        log.info("복약 알림 시간 수정 - timeId: {}, newTime: {}", timeId, request.takeTime());

        MedicationTime oldTime = findActiveTime(timeId);
        if (oldTime.getTakeTime().equals(request.takeTime())) {
            return MedicationTimeResponse.from(oldTime);
        }

        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = DosePolicy.logicalDateOf(now);
        boolean recordedToday = retire(oldTime, today);
        LocalDate effectiveFrom = recordedToday ? today.plusDays(1) : today;
        MedicationTime newTime = medicationTimeRepository.save(new MedicationTime(
                oldTime.getMedicationSchedule(), request.takeTime(), effectiveFrom, now));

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
    public void deleteMedicationTime(Long timeId) {
        log.info("복약 알림 시간 삭제 - timeId: {}", timeId);

        MedicationTime time = findActiveTime(timeId);
        retire(time, DosePolicy.logicalDateOf(LocalDateTime.now(clock)));

        log.info("복약 알림 시간 삭제 완료 - timeId: {}", timeId);
    }

    /**
     * 복용 시각 끝내기 (삭제·수정 공통). 회차가 사라지기 시작하는 시점을 deleted_at 에 남긴다.
     * <ul>
     *   <li>변경한 논리일(04:00 기준) 전 회차는 그대로 (기록이 없으면 놓침 그대로)</li>
     *   <li>변경한 날 회차는 기록이 있으면 남기고(deleted_at = 다음 논리일 04:00), 없으면 없앤다(deleted_at = 그날 04:00)</li>
     * </ul>
     * 예전에는 삭제한 순간을 deleted_at 에 넣어, 그날 이미 '안 먹음' 등으로 기록한 회차도 예정 시각이 지나지 않았으면 사라지고
     * 이미 지난 기록 없는 회차는 남아 같은 날 회차가 겹쳤다 (QA-019: 복용률 75% → 100%).
     *
     * @return 변경한 날 회차에 기록이 있었는지
     */
    private boolean retire(MedicationTime time, LocalDate today) {
        boolean recordedToday = medicationRecordRepository
                .existsByMedicationTime_MedicationTimeIdAndScheduledDate(time.getMedicationTimeId(), today);
        LocalDate firstDayWithout = recordedToday ? today.plusDays(1) : today;
        time.delete(firstDayWithout.atTime(DosePolicy.DAY_START));
        return recordedToday;
    }

    /**
     * 삭제되지 않은 알림 시간 조회 (삭제된 시간은 404)
     */
    private MedicationTime findActiveTime(Long timeId) {
        return medicationTimeRepository.findByIdWithScheduleAndMember(timeId)
                .filter(time -> !time.isDeleted())
                .orElseThrow(MedicationTimeNotFoundException::new);
    }

    /**
     * 알림 시간이 특정 회원의 것인지 확인
     */
    public boolean isOwnedByMember(Long timeId, Long memberId) {
        return medicationTimeRepository.existsByIdAndMemberId(timeId, memberId);
    }

    /**
     * 스케줄을 만든 날(논리적 날짜)에 추가한 시각은 처음부터 있던 시각으로 보고 복용 시작일부터 적용한다.
     * 그 뒤에 추가한 시각은 추가한 날부터 적용해 지난 날짜에 놓친 회차가 생기지 않게 한다.
     */
    private LocalDate resolveEffectiveFrom(MedicationSchedule schedule) {
        LocalDate today = DosePolicy.logicalDateOf(LocalDateTime.now(clock));
        LocalDateTime createdAt = schedule.getCreatedAt();
        if (createdAt != null && !today.isAfter(DosePolicy.logicalDateOf(createdAt))) {
            return schedule.getStartOfAd();
        }
        return today;
    }
}
