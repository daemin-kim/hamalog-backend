package com.Hamalog.service.medication;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.MedicationDose;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.ScheduleDoseProgress;
import com.Hamalog.dto.medication.projection.ScheduleGroupProjection;
import com.Hamalog.dto.medication.response.DailyDoseResponse;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 하루 복용 회차 조회 서비스
 *
 * 홈 화면이 스케줄·시간·기록을 따로 불러 계산하지 않도록 그날의 회차와 상태를 한 번에 내려준다.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class MedicationDoseQueryService {

    private final MedicationDoseReader medicationDoseReader;
    private final MedicationScheduleGroupService medicationScheduleGroupService;
    private final Clock clock;

    /**
     * 하루 복용 회차 조회
     *
     * @param memberId 인증된 회원 ID
     * @param date     논리적 날짜 (null 이면 오늘. 새벽 04:00 전에는 전날)
     */
    public DailyDoseResponse getDailyDoses(Long memberId, LocalDate date) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate targetDate = date != null ? date : DosePolicy.logicalDateOf(now);
        log.debug("하루 복용 회차 조회 - memberId: {}, date: {}", memberId, targetDate);

        List<MedicationDose> doses = medicationDoseReader.readDoses(memberId, targetDate, targetDate, now);
        Map<Long, MedicationSchedule> schedules = new LinkedHashMap<>();
        doses.forEach(dose -> schedules.putIfAbsent(dose.schedule().getMedicationScheduleId(), dose.schedule()));
        Set<Long> scheduleIds = schedules.keySet();
        Map<Long, ScheduleDoseProgress> progress = medicationDoseReader.progressBySchedule(schedules.values());
        // 홈 약 줄의 그룹 색 점·이름 (스케줄 ID 로 한 번에)
        Map<Long, ScheduleGroupProjection> groups = medicationScheduleGroupService.findGroupsBySchedules(scheduleIds);

        return DailyDoseResponse.of(targetDate, doses, progress, groups);
    }
}
