package com.Hamalog.service.medication;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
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
     * 알림 시간 수정
     */
    @Transactional(rollbackFor = {Exception.class})
    public MedicationTimeResponse updateMedicationTime(Long timeId, MedicationTimeUpdateRequest request) {
        log.info("복약 알림 시간 수정 - timeId: {}, newTime: {}", timeId, request.takeTime());

        MedicationTime time = findActiveTime(timeId);

        time.updateTime(request.takeTime());

        log.info("복약 알림 시간 수정 완료 - timeId: {}", timeId);
        return MedicationTimeResponse.from(time);
    }

    /**
     * 알림 시간 삭제 (soft delete)
     * 행을 지우면 FK(ON DELETE CASCADE)로 과거 복약 기록까지 사라지므로 삭제 시각만 남긴다.
     * 삭제 이후 회차는 생성되지 않고, 삭제 전 회차·기록·통계는 유지된다.
     */
    @Transactional(rollbackFor = {Exception.class})
    public void deleteMedicationTime(Long timeId) {
        log.info("복약 알림 시간 삭제 - timeId: {}", timeId);

        MedicationTime time = findActiveTime(timeId);
        time.delete(LocalDateTime.now(clock));

        log.info("복약 알림 시간 삭제 완료 - timeId: {}", timeId);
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
