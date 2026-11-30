package com.Hamalog.service.medication;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.MedicationDose;
import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.domain.medication.ScheduleDoseProgress;
import com.Hamalog.dto.medication.projection.RecordedDoseProjection;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 복용 회차 조회기
 *
 * 회원의 활성 스케줄 × 복용 시각 × 날짜로 회차를 펼치고, 회차별 복약 기록을 붙여 상태를 계산한다.
 * 하루 회차 조회, 복약 통계, 미복용 알림이 같은 계산을 쓰도록 한 곳에 둔다.
 * 조회 쿼리는 스케줄(+복용 시각) 1번, 기간 내 기록 1번으로 끝난다.
 */
@Component
@RequiredArgsConstructor
public class MedicationDoseReader {

    private final MedicationScheduleRepository medicationScheduleRepository;
    private final MedicationRecordRepository medicationRecordRepository;
    private final DosePolicy dosePolicy;

    /**
     * 회원의 활성 스케줄 (복용 시각 포함, 삭제된 시각도 포함)
     */
    public List<MedicationSchedule> findActiveSchedules(Long memberId) {
        return medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(memberId);
    }

    /**
     * 회원의 [from, to] 논리적 날짜 회차 목록 (날짜 → 화면 정렬 순)
     */
    public List<MedicationDose> readDoses(Long memberId, LocalDate from, LocalDate to, LocalDateTime now) {
        return readDoses(memberId, findActiveSchedules(memberId), from, to, now);
    }

    /**
     * 이미 조회한 스케줄로 [from, to] 회차 목록을 계산
     */
    public List<MedicationDose> readDoses(
            Long memberId,
            List<MedicationSchedule> schedules,
            LocalDate from,
            LocalDate to,
            LocalDateTime now
    ) {
        if (schedules.isEmpty() || from.isAfter(to)) {
            return List.of();
        }
        List<MedicationRecord> records = medicationRecordRepository
                .findByMemberIdAndScheduledDateBetween(memberId, from, to);
        return expand(schedules, records, from, to, now);
    }

    /**
     * 회차 펼치기 (순수 계산)
     *
     * 포함 조건: 회차 대상 스케줄 && startOfAd ≤ 날짜 ≤ 종료일 && 시각 적용일 ≤ 날짜 && 예정 일시가 시각 삭제·복용 끝내기 전
     */
    public List<MedicationDose> expand(
            List<MedicationSchedule> schedules,
            List<MedicationRecord> records,
            LocalDate from,
            LocalDate to,
            LocalDateTime now
    ) {
        Map<DoseKey, MedicationRecord> recordByDose = new HashMap<>();
        for (MedicationRecord record : records) {
            if (record.getScheduledDate() != null) {
                recordByDose.put(
                        new DoseKey(record.getMedicationTime().getMedicationTimeId(), record.getScheduledDate()),
                        record
                );
            }
        }

        List<MedicationDose> doses = new ArrayList<>();
        for (MedicationSchedule schedule : schedules) {
            if (!schedule.isDoseTarget()) {
                continue;
            }
            LocalDate start = latest(from, schedule.getStartOfAd());
            LocalDate end = earliest(to, schedule.getEndDate());

            for (MedicationTime time : schedule.getMedicationTimes()) {
                for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
                    // 나중에 추가한 시각은 추가한 날부터, 삭제된 시각·복용을 끝낸 스케줄은 그 전에 예정됐던 회차만
                    MedicationRecord record = recordByDose.get(new DoseKey(time.getMedicationTimeId(), date));
                    // 복용을 끝낸 뒤 예정이던 회차도 끝내기 전에 기록했으면 남긴다 (R4-001)
                    if (!schedule.hasDose(time, date, record != null)) {
                        continue;
                    }
                    doses.add(MedicationDose.of(schedule, time, date, record, dosePolicy, now));
                }
            }
        }

        doses.sort(Comparator.comparing(MedicationDose::date).thenComparing(MedicationDose.DISPLAY_ORDER));
        return doses;
    }

    /**
     * 스케줄별 진행 (누적 복용 횟수·전체 회차·순번, 쿼리 1번).
     *
     * <p>회차 목록과 같은 규칙({@link MedicationSchedule#hasDose})의 회차만 센다 - 미리 기록한 뒤 복용을 끝냈거나 시각을 지운 회차,
     * 기간을 줄여 밖으로 밀려난 회차의 기록은 빠진다. 기록하지 않은 등록 전 회차(D44)도 전체 회차에서 빠진다.
     *
     * @param schedules 복용 시각까지 불러온 스케줄
     */
    public Map<Long, ScheduleDoseProgress> progressBySchedule(Collection<MedicationSchedule> schedules) {
        if (schedules.isEmpty()) {
            return Map.of();
        }
        Map<Long, MedicationSchedule> byId = new HashMap<>();
        schedules.forEach(schedule -> byId.put(schedule.getMedicationScheduleId(), schedule));
        Map<Long, List<ScheduleDoseProgress.RecordedDose>> recordsBySchedule = new HashMap<>();
        for (RecordedDoseProjection row : medicationRecordRepository.findRecordedDosesByScheduleIds(byId.keySet())) {
            recordsBySchedule.computeIfAbsent(row.scheduleId(), id -> new ArrayList<>())
                    .add(new ScheduleDoseProgress.RecordedDose(row.timeId(), row.scheduledDate(), Boolean.TRUE.equals(row.taken())));
        }
        Map<Long, ScheduleDoseProgress> progress = new HashMap<>();
        byId.forEach((id, schedule) ->
                progress.put(id, ScheduleDoseProgress.of(schedule, recordsBySchedule.getOrDefault(id, List.of()))));
        return progress;
    }

    private static LocalDate latest(LocalDate a, LocalDate b) {
        return a.isAfter(b) ? a : b;
    }

    private static LocalDate earliest(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }

    private record DoseKey(Long medicationTimeId, LocalDate date) {
    }
}
