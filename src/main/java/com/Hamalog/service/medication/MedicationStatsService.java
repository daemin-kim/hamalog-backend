package com.Hamalog.service.medication;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.DoseTally;
import com.Hamalog.domain.medication.MedicationDose;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.dto.medication.response.MedicationAdherenceResponse;
import com.Hamalog.dto.medication.response.MedicationAdherenceResponse.DailyAdherenceStat;
import com.Hamalog.dto.medication.response.MedicationSummaryResponse;
import com.Hamalog.dto.medication.response.MedicationSummaryResponse.ScheduleSummary;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.member.MemberNotFoundException;
import com.Hamalog.repository.member.MemberRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 복약 통계 서비스
 *
 * 복약 기록이 아니라 복용 회차(활성 스케줄 × 복용 시각 × 날짜)를 기준으로 집계한다.
 * 분모 = 시간이 지난 회차(TAKEN·TAKEN_LATE·SKIPPED·MISSED, 기록 없는 회차 포함), 분자 = TAKEN + TAKEN_LATE.
 * 예정 회차에 대한 복용 기록만 분자가 되므로 이행률은 100% 를 넘지 않는다.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class MedicationStatsService {

    /** 이행률 조회 최대 기간 (양 끝 포함). 날짜마다 통계 객체를 만들므로 범위를 묶는다 (수면·증상 목록과 같은 366일) */
    public static final int MAX_ADHERENCE_DAYS = 366;

    /** 스케줄별 누적 통계를 계산할 최대 과거 기간 (오늘 포함). 오래전에 시작한 스케줄도 이 기간만 펼친다 */
    public static final int MAX_SUMMARY_DAYS = 366;

    private final MemberRepository memberRepository;
    private final MedicationDoseReader medicationDoseReader;
    private final Clock clock;

    /**
     * 기간별 복약 이행률 조회
     *
     * @throws CustomException INVALID_QUERY_RANGE(400) - startDate > endDate 이거나 {@value #MAX_ADHERENCE_DAYS}일 초과
     */
    public MedicationAdherenceResponse getAdherence(Long memberId, LocalDate startDate, LocalDate endDate) {
        log.info("복약 이행률 조회 - memberId: {}, period: {} ~ {}", memberId, startDate, endDate);

        validateRange(startDate, endDate);
        validateMemberExists(memberId);

        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = DosePolicy.logicalDateOf(now);

        // 미래 날짜 회차는 분모에 들어갈 수 없으므로 오늘까지만 계산
        LocalDate calculationEnd = endDate.isAfter(today) ? today : endDate;
        Map<LocalDate, List<MedicationDose>> dosesByDate = medicationDoseReader
                .readDoses(memberId, startDate, calculationEnd, now).stream()
                .collect(Collectors.groupingBy(MedicationDose::date));

        List<DailyAdherenceStat> dailyStats = new ArrayList<>();
        List<LocalDate> missedDates = new ArrayList<>();
        long totalScheduled = 0;
        long totalTaken = 0;

        for (LocalDate date = startDate; !date.isAfter(endDate); date = date.plusDays(1)) {
            DoseTally tally = DoseTally.of(dosesByDate.getOrDefault(date, List.of()));
            dailyStats.add(new DailyAdherenceStat(date, tally.counted(), tally.takenTotal(), tally.rate()));

            // 시간이 지난 회차가 있는데 하나도 복용하지 않은 날
            if (tally.counted() > 0 && tally.takenTotal() == 0) {
                missedDates.add(date);
            }
            totalScheduled += tally.counted();
            totalTaken += tally.takenTotal();
        }

        return MedicationAdherenceResponse.of(
                startDate, endDate, totalScheduled, totalTaken, missedDates, dailyStats
        );
    }

    /**
     * 복약 현황 요약 조회 (오늘 / 이번 주 / 이번 달 / 스케줄별)
     */
    public MedicationSummaryResponse getSummary(Long memberId) {
        log.info("복약 현황 요약 조회 - memberId: {}", memberId);

        validateMemberExists(memberId);

        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = DosePolicy.logicalDateOf(now);
        LocalDate weekStart = today.minusDays(today.getDayOfWeek().getValue() - 1);
        LocalDate monthStart = today.withDayOfMonth(1);

        List<MedicationSchedule> schedules = medicationDoseReader.findActiveSchedules(memberId).stream()
                .sorted(Comparator.comparing(MedicationSchedule::getMedicationScheduleId))
                .toList();

        // 스케줄별 누적 통계까지 한 번에 계산하도록 가장 이른 복약 시작일부터 오늘까지 회차를 펼친다.
        // 시작일은 사용자가 정하므로(아주 먼 과거도 가능) 최근 MAX_SUMMARY_DAYS 일로 묶는다
        LocalDate oldestAllowed = today.minusDays(MAX_SUMMARY_DAYS - 1L);
        LocalDate earliestStart = schedules.stream()
                .map(MedicationSchedule::getStartOfAd)
                .min(Comparator.naturalOrder())
                .filter(start -> start.isAfter(oldestAllowed))
                .orElse(schedules.isEmpty() ? today : oldestAllowed);
        List<MedicationDose> doses = medicationDoseReader.readDoses(memberId, schedules, earliestStart, today, now);

        DoseTally todayTally = tally(doses, dose -> dose.date().equals(today));
        DoseTally weeklyTally = tally(doses, dose -> !dose.date().isBefore(weekStart));
        DoseTally monthlyTally = tally(doses, dose -> !dose.date().isBefore(monthStart));

        // 스케줄 수·스케줄별 요약은 지금 먹고 있는 약만 (리포트 activeNames 와 같은 기준). 복용을 끝냈거나 기간이 지난 약의
        // 지난 회차는 위 오늘·주간·월간 집계에 그대로 들어간다 (예전에는 끝낸 약도 활성 스케줄 수·요약에 섞였다)
        List<MedicationSchedule> ongoing = schedules.stream()
                .filter(schedule -> Boolean.TRUE.equals(schedule.getIsActive()) && schedule.isWithinPeriod(today))
                .toList();
        return MedicationSummaryResponse.of(
                ongoing.size(),
                todayTally.scheduled(),
                todayTally.takenTotal(),
                todayTally.rate(),
                weeklyTally.rate(),
                monthlyTally.rate(),
                getScheduleSummaries(ongoing, doses)
        );
    }

    private List<ScheduleSummary> getScheduleSummaries(List<MedicationSchedule> schedules, List<MedicationDose> doses) {
        Map<Long, List<MedicationDose>> dosesBySchedule = doses.stream()
                .collect(Collectors.groupingBy(dose -> dose.schedule().getMedicationScheduleId()));

        return schedules.stream()
                .map(schedule -> {
                    DoseTally tally = DoseTally.of(
                            dosesBySchedule.getOrDefault(schedule.getMedicationScheduleId(), List.of()));
                    return new ScheduleSummary(
                            schedule.getMedicationScheduleId(),
                            schedule.getName(),
                            null, // 별명 필드 없음
                            tally.counted(),
                            tally.takenTotal(),
                            tally.rate()
                    );
                })
                .toList();
    }

    private DoseTally tally(List<MedicationDose> doses, Predicate<MedicationDose> filter) {
        return DoseTally.of(doses.stream().filter(filter).toList());
    }

    private static void validateRange(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null || startDate.isAfter(endDate)
                || ChronoUnit.DAYS.between(startDate, endDate) + 1 > MAX_ADHERENCE_DAYS) {
            throw new CustomException(ErrorCode.INVALID_QUERY_RANGE);
        }
    }

    private void validateMemberExists(Long memberId) {
        if (!memberRepository.existsById(memberId)) {
            throw new MemberNotFoundException();
        }
    }
}
