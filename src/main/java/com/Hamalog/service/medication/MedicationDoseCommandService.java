package com.Hamalog.service.medication;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.MedicationDose;
import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.domain.medication.ScheduleDoseProgress;
import com.Hamalog.dto.hama.response.MissionRewardResponse;
import com.Hamalog.dto.medication.request.DoseBatchRequest;
import com.Hamalog.dto.medication.request.DoseRecordRequest;
import com.Hamalog.dto.medication.response.DailyDoseResponse;
import com.Hamalog.dto.medication.response.DoseResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.medication.MedicationScheduleNotFoundException;
import com.Hamalog.exception.medication.MedicationTimeNotFoundException;
import com.Hamalog.exception.validation.InvalidInputException;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.service.hama.MissionRewardService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 복용 회차 기록 서비스 (회차 기준 upsert)
 *
 * 회차 = (스케줄, 복용 시각, 논리적 날짜). 같은 회차에 여러 번 기록해도 복약 기록은 1건이다.
 * 기록 가능한 날짜는 복약 기간 안에서 오늘(논리적 날짜)을 포함한 7일, 즉 오늘−6일 ~ 오늘이다 (UX D8).
 * 예정 시각이 아직 오지 않은 오늘 회차도 미리 기록할 수 있다.
 *
 * 오늘 회차를 기록해 오늘 예정 회차가 모두 기록되면 '오늘 약 기록' 미션 코인을 같은 트랜잭션에서 지급하고
 * 응답 rewards 에 담는다 (기록 취소는 코인을 회수하지 않는다). 코인 확인이 다른 요청의 커밋을 보도록 쓰기는
 * READ_COMMITTED 로 연다 ({@link MissionRewardService}).
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class MedicationDoseCommandService {

    /** 과거 회차 소급 기록 가능 일수 - 오늘 포함 7일 = 오늘 − 6일까지 (UX D8, 예전에는 오늘 − 7일까지라 하루 더 열려 있었다) */
    static final int MAX_BACKFILL_DAYS = 6;

    private static final Comparator<DoseBatchRequest.DoseKey> DOSE_KEY_ORDER = Comparator
            .comparing(DoseBatchRequest.DoseKey::scheduleId)
            .thenComparing(DoseBatchRequest.DoseKey::timeId);

    private final MedicationScheduleRepository medicationScheduleRepository;
    private final MedicationRecordRepository medicationRecordRepository;
    private final MedicationDoseReader medicationDoseReader;
    private final MedicationDoseQueryService medicationDoseQueryService;
    private final DosePolicy dosePolicy;
    private final MissionRewardService missionRewardService;
    private final MedicationScheduleGroupService medicationScheduleGroupService;
    private final Clock clock;

    /**
     * 회차 기록 (없으면 생성, 있으면 덮어쓰기)
     *
     * @throws MedicationScheduleNotFoundException 스케줄 없음 (404)
     * @throws CustomException                     다른 회원의 스케줄 (403 FORBIDDEN)
     * @throws MedicationTimeNotFoundException     스케줄 소속이 아니거나 그 회차 전에 삭제된 복용 시각 (404)
     * @throws InvalidInputException               기록할 수 없는 날짜 (400 INVALID_DOSE_DATE), 미래 복용 시각 (400)
     */
    @Transactional(rollbackFor = {Exception.class}, isolation = Isolation.READ_COMMITTED)
    public DoseResponse recordDose(
            Long memberId,
            Long scheduleId,
            Long timeId,
            LocalDate date,
            DoseRecordRequest request
    ) {
        LocalDateTime now = LocalDateTime.now(clock);
        DoseTarget target = loadTarget(memberId, scheduleId, timeId, date, now);

        boolean taken = request.status() == DoseRecordRequest.Status.TAKEN;
        LocalDateTime takenAt = taken ? resolveTakenAt(request.takenAt(), now) : null;
        MedicationRecord record = upsert(target, taken, takenAt);

        log.info("복용 회차 기록 - memberId: {}, scheduleId: {}, timeId: {}, date: {}, status: {}",
                memberId, scheduleId, timeId, date, request.status());

        List<MissionRewardResponse> rewards = missionRewardService.rewardDoseRecorded(memberId, date);

        MedicationDose dose = MedicationDose.of(target.schedule(), target.time(), date, record, dosePolicy, now);
        ScheduleDoseProgress progress = medicationDoseReader.progressBySchedule(List.of(target.schedule())).get(scheduleId);
        return DoseResponse.from(dose, progress, medicationScheduleGroupService.findGroupOfSchedule(scheduleId))
                .withRewards(rewards);
    }

    /**
     * 회차 기록 취소 (기록이 없어도 성공)
     */
    @Transactional(rollbackFor = {Exception.class})
    public void cancelDose(Long memberId, Long scheduleId, Long timeId, LocalDate date) {
        LocalDateTime now = LocalDateTime.now(clock);
        DoseTarget target = loadTarget(memberId, scheduleId, timeId, date, now);

        medicationRecordRepository
                .findDoseRecordForUpdate(target.time().getMedicationTimeId(), date)
                .ifPresent(medicationRecordRepository::delete);

        log.info("복용 회차 기록 취소 - memberId: {}, scheduleId: {}, timeId: {}, date: {}",
                memberId, scheduleId, timeId, date);
    }

    /**
     * 여러 회차를 한 번에 복용으로 기록 (하나라도 실패하면 전체 롤백)
     *
     * @return 기록 후 그날의 회차 목록 (+ 지급된 미션 보상)
     */
    @Transactional(rollbackFor = {Exception.class}, isolation = Isolation.READ_COMMITTED)
    public DailyDoseResponse recordDosesBatch(Long memberId, DoseBatchRequest request) {
        LocalDateTime now = LocalDateTime.now(clock);

        // 잠금 순서를 고정해 같은 회차가 겹친 일괄 기록끼리 교착하지 않게 한다
        List<DoseBatchRequest.DoseKey> keys = request.doses().stream()
                .sorted(DOSE_KEY_ORDER)
                .toList();
        for (DoseBatchRequest.DoseKey key : keys) {
            DoseTarget target = loadTarget(memberId, key.scheduleId(), key.timeId(), request.date(), now);
            // 예정 시각 기록이라도 아직 오지 않은 회차는 현재 시각으로 기록 (미래 복용 시각 방지)
            LocalDateTime takenAt = request.usePlannedTime() && target.plannedAt().isBefore(now)
                    ? target.plannedAt()
                    : now;
            upsert(target, true, takenAt);
        }

        log.info("복용 회차 일괄 기록 - memberId: {}, date: {}, count: {}, takenAt: {}",
                memberId, request.date(), request.doses().size(), request.usePlannedTime() ? "PLANNED" : "NOW");

        List<MissionRewardResponse> rewards = missionRewardService.rewardDoseRecorded(memberId, request.date());
        return medicationDoseQueryService.getDailyDoses(memberId, request.date()).withRewards(rewards);
    }

    // ========== Private Methods ==========

    /**
     * 회차 검증: 스케줄 존재 → 소유권 → 복용 시각 소속 → 날짜 범위 → 삭제 전 회차 → 회차가 있는지
     * (하루 회차 조회와 같은 규칙 {@link MedicationSchedule#hasDose} - 복용을 끝낸 뒤·시각 적용 전 회차는 없다)
     */
    private DoseTarget loadTarget(Long memberId, Long scheduleId, Long timeId, LocalDate date, LocalDateTime now) {
        MedicationSchedule schedule = medicationScheduleRepository.findById(scheduleId)
                .orElseThrow(MedicationScheduleNotFoundException::new);

        if (!schedule.getMember().getMemberId().equals(memberId)) {
            log.warn("다른 회원의 복용 회차 접근 시도 - memberId: {}, scheduleId: {}", memberId, scheduleId);
            throw new MedicationScheduleNotFoundException(); // 없거나 남의 것 → 404
        }

        MedicationTime time = schedule.findMedicationTimeById(timeId);
        if (time == null) {
            throw new MedicationTimeNotFoundException();
        }

        validateDoseDate(schedule, date, now);

        LocalDateTime plannedAt = DosePolicy.plannedAt(date, time.getTakeTime());
        // 복용을 끝낸 뒤 예정이던 회차라도 끝내기 전에 기록한 것은 보이므로(R4-001) 그 기록의 수정·취소는 받는다.
        // 새 기록은 끝낸 날에만 받는다 (취소 뒤 되돌리기, R4-008). 다음 날부터는 기록 없는 끝낸 뒤 회차는 없다
        boolean recorded = medicationRecordRepository
                .existsByMedicationTime_MedicationTimeIdAndScheduledDate(time.getMedicationTimeId(), date);
        // 지운 시각은 그날 지운 뒤 회차에 기록이 남아 있을 때만 (그 기록의 수정·취소), 그 밖에는 없는 시각
        if (time.isDeletedAt(plannedAt) && !schedule.hasDose(time, date, recorded)) {
            throw new MedicationTimeNotFoundException();
        }
        if (!schedule.acceptsRecord(time, date, recorded, DosePolicy.logicalDateOf(now))) {
            // 복용을 끝낸 뒤, 나중에 추가한 시각의 적용일 전, 복용 끝(비활성) 스케줄 - 예전에는 기록돼 누적 횟수·연속 기록에 섞였다
            log.warn("회차가 없는 날짜 기록 시도 - scheduleId: {}, timeId: {}, date: {}", scheduleId, timeId, date);
            throw new InvalidInputException(ErrorCode.INVALID_DOSE_DATE);
        }

        return new DoseTarget(schedule, time, date, plannedAt);
    }

    /**
     * 기록 가능한 날짜: 오늘(논리적 날짜) - 6일 ≤ date ≤ 오늘 (오늘 포함 7일), 그리고 복약 기간 안
     */
    private void validateDoseDate(MedicationSchedule schedule, LocalDate date, LocalDateTime now) {
        LocalDate today = DosePolicy.logicalDateOf(now);
        boolean outOfWindow = date.isAfter(today) || date.isBefore(today.minusDays(MAX_BACKFILL_DAYS));
        if (outOfWindow || !schedule.isWithinPeriod(date)) {
            log.warn("기록할 수 없는 복용 회차 날짜 - scheduleId: {}, date: {}, today: {}",
                    schedule.getMedicationScheduleId(), date, today);
            throw new InvalidInputException(ErrorCode.INVALID_DOSE_DATE);
        }
    }

    /**
     * 복용 시각: 생략 시 현재 시각, 미래 시각은 거부
     */
    private LocalDateTime resolveTakenAt(LocalDateTime requested, LocalDateTime now) {
        if (requested == null) {
            return now;
        }
        if (requested.isAfter(now)) {
            throw new InvalidInputException(ErrorCode.INVALID_PARAMETER);
        }
        return requested;
    }

    /**
     * 회차 기록 덮어쓰기 또는 생성
     *
     * 기존 기록은 행 잠금으로 읽는다: 같은 회차에 거의 동시에 들어온 기록(두 기기, 연타)은 차례로 덮어쓰고
     * 낙관적 락 충돌(409)로 실패하지 않는다. 기록이 없던 회차를 정확히 동시에 처음 만들면 유니크 제약
     * (uk_medication_record_time_date) 으로 한쪽만 409 RESOURCE_CONFLICT 가 된다.
     */
    private MedicationRecord upsert(DoseTarget target, boolean taken, LocalDateTime takenAt) {
        Optional<MedicationRecord> existing = medicationRecordRepository
                .findDoseRecordForUpdate(target.time().getMedicationTimeId(), target.date());

        if (existing.isPresent()) {
            MedicationRecord record = existing.get();
            record.update(taken, takenAt);
            return record;
        }

        return medicationRecordRepository.save(new MedicationRecord(
                target.schedule(), target.time(), target.date(), taken, takenAt));
    }

    private record DoseTarget(
            MedicationSchedule schedule,
            MedicationTime time,
            LocalDate date,
            LocalDateTime plannedAt
    ) {
    }
}
