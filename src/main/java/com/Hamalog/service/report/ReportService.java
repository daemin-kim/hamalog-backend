package com.Hamalog.service.report;

import com.Hamalog.domain.activity.LogicalDateRange;
import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.DoseStatus;
import com.Hamalog.domain.medication.DoseTally;
import com.Hamalog.domain.medication.MedicationDose;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.report.MoodStats;
import com.Hamalog.domain.report.MoodStats.MoodEntry;
import com.Hamalog.domain.report.ReportFeedbackRules;
import com.Hamalog.domain.report.ReportPeriod;
import com.Hamalog.domain.report.SleepStats;
import com.Hamalog.domain.report.SymptomEntry;
import com.Hamalog.domain.report.SymptomStats;
import com.Hamalog.domain.sleep.SleepRecord;
import com.Hamalog.dto.report.response.ReportResponse;
import com.Hamalog.dto.report.response.ReportResponse.MedicationReport;
import com.Hamalog.dto.report.response.ReportResponse.MoodReport;
import com.Hamalog.dto.report.response.ReportResponse.ScheduleAdherence;
import com.Hamalog.dto.report.response.ReportResponse.SleepReport;
import com.Hamalog.dto.report.response.ReportResponse.SymptomReport;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.repository.diary.MoodDiaryRepository;
import com.Hamalog.repository.sideEffect.SideEffectSideEffectRecordRepository;
import com.Hamalog.repository.sleep.SleepRecordRepository;
import com.Hamalog.service.medication.MedicationDoseReader;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 리포트 집계 서비스 (G15)
 *
 * 리포트 탭의 종합·수면·증상·마음 세그먼트를 한 번의 응답으로 만든다. 기간은 오늘로 끝나는 7·30·60일이며,
 * 변화 문장을 위해 바로 앞의 같은 길이 기간도 함께 읽는다.
 * 조회 수: 스케줄 1 + 복약 기록 1 (회차 계산, {@link MedicationDoseReader}) + 수면 1 + 증상 1 + 일기 1 (모두 이전 기간 포함).
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class ReportService {

    /** 지난 회차를 소급 기록할 수 있는 일수 (오늘 포함, D8) */
    static final int DOSE_BACKFILL_DAYS = 7;

    private final MedicationDoseReader medicationDoseReader;
    private final SleepRecordRepository sleepRecordRepository;
    private final SideEffectSideEffectRecordRepository sideEffectSideEffectRecordRepository;
    private final MoodDiaryRepository moodDiaryRepository;
    private final Clock clock;

    /**
     * 리포트 조회
     *
     * @param memberId 인증된 회원 ID
     * @param days     기간 일수 (7 / 30 / 60), 끝 = 오늘
     * @throws CustomException INVALID_REPORT_PERIOD(400) - 7·30·60 이 아닌 기간
     */
    public ReportResponse getReport(Long memberId, int days) {
        ReportPeriod period = ReportPeriod.ofDays(days)
                .orElseThrow(() -> new CustomException(ErrorCode.INVALID_REPORT_PERIOD));
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = DosePolicy.logicalDateOf(now);
        LogicalDateRange current = LogicalDateRange.endingAt(today, period.getDays());
        LogicalDateRange previous = current.previous();
        log.debug("리포트 조회 - memberId: {}, period: {} ~ {}", memberId, current.from(), current.to());

        // 복약: 이번 + 이전 기간 회차를 한 번에 펼친다
        List<MedicationSchedule> schedules = medicationDoseReader.findActiveSchedules(memberId);
        List<MedicationDose> doses = medicationDoseReader.readDoses(
                memberId, schedules, previous.from(), current.to(), now);
        List<MedicationDose> currentDoses = within(doses, current);
        MedicationReport medication = medicationReport(schedules, currentDoses, within(doses, previous), today, days);

        // 수면: 이번 + 이전 기간
        List<SleepRecord> sleeps = sleepRecordRepository
                .findByMember_MemberIdAndRecordDateBetweenOrderByRecordDateAsc(memberId, previous.from(), current.to());
        List<SleepRecord> currentSleeps = sleeps.stream().filter(s -> current.contains(s.getRecordDate())).toList();
        SleepStats sleepStats = SleepStats.of(currentSleeps);
        SleepStats previousSleepStats = SleepStats.of(
                sleeps.stream().filter(s -> previous.contains(s.getRecordDate())).toList());
        SleepReport sleep = SleepReport.of(sleepStats, previousSleepStats, currentSleeps,
                ReportFeedbackRules.texts(ReportFeedbackRules.sleep(days, sleepStats, previousSleepStats)));

        // 증상: 이번 + 이전 기간 (기록 시각 04:00 기준)
        List<SymptomEntry> allSymptomEntries = sideEffectSideEffectRecordRepository
                .findWithRecordByMemberIdAndCreatedAtRange(memberId, previous.startAt(), current.endBefore()).stream()
                .map(SymptomEntry::from)
                .toList();
        List<SymptomEntry> symptomEntries = allSymptomEntries.stream().filter(e -> current.contains(e.date())).toList();
        SymptomStats symptomStats = SymptomStats.of(allSymptomEntries, current);
        SymptomStats previousSymptomStats = SymptomStats.of(allSymptomEntries, previous);
        SymptomReport symptom = SymptomReport.of(symptomStats, previousSymptomStats,
                SymptomStats.categoryCounts(allSymptomEntries, current),
                ReportFeedbackRules.texts(ReportFeedbackRules.symptom(days, symptomStats, today)));

        // 마음: 이번 + 이전 기간 (내용은 읽지 않음)
        List<MoodEntry> moodEntries = moodDiaryRepository
                .findProjectionsByMemberIdAndDateRange(memberId, previous.from(), current.to()).stream()
                .map(diary -> new MoodEntry(diary.diaryDate(), diary.moodType()))
                .toList();
        MoodStats moodStats = MoodStats.of(moodEntries, current);
        MoodStats previousMoodStats = MoodStats.of(moodEntries, previous);
        MoodReport mood = MoodReport.of(moodStats, previousMoodStats,
                ReportFeedbackRules.texts(ReportFeedbackRules.mood(days, moodStats, previousMoodStats)));

        // 종합: 무엇이든 기록한 날
        Set<LocalDate> recordDates = new HashSet<>(recordedDoseDates(currentDoses));
        currentSleeps.forEach(s -> recordDates.add(s.getRecordDate()));
        symptomEntries.forEach(entry -> recordDates.add(entry.date()));
        moodStats.daily().forEach(entry -> recordDates.add(entry.date()));
        int recordDays = (int) recordDates.stream().filter(current::contains).count();

        return new ReportResponse(
                current.from(),
                current.to(),
                days,
                recordDays,
                ReportPeriod.hasEnoughData(recordDays),
                medication,
                sleep,
                symptom,
                mood);
    }

    private MedicationReport medicationReport(
            List<MedicationSchedule> schedules,
            List<MedicationDose> currentDoses,
            List<MedicationDose> previousDoses,
            LocalDate today,
            int days
    ) {
        DoseTally current = DoseTally.of(currentDoses);
        DoseTally previous = DoseTally.of(previousDoses);

        Map<Long, List<MedicationDose>> dosesBySchedule = currentDoses.stream()
                .collect(Collectors.groupingBy(dose -> dose.schedule().getMedicationScheduleId()));
        List<ScheduleAdherence> perSchedule = schedules.stream()
                .filter(schedule -> dosesBySchedule.containsKey(schedule.getMedicationScheduleId()))
                .map(schedule -> ScheduleAdherence.of(schedule,
                        DoseTally.of(dosesBySchedule.get(schedule.getMedicationScheduleId()))))
                .filter(adherence -> adherence.counted() > 0)
                .sorted(Comparator.comparing(ScheduleAdherence::name).thenComparing(ScheduleAdherence::scheduleId))
                .toList();

        List<String> activeNames = schedules.stream()
                .filter(schedule -> Boolean.TRUE.equals(schedule.getIsActive()) && schedule.isWithinPeriod(today))
                .map(MedicationSchedule::getName)
                .sorted()
                .toList();

        LocalDate backfillFrom = today.minusDays(DOSE_BACKFILL_DAYS - 1L);
        int recentMissed = (int) currentDoses.stream()
                .filter(dose -> dose.status() == DoseStatus.MISSED && !dose.date().isBefore(backfillFrom))
                .count();

        return MedicationReport.of(
                activeNames,
                current,
                previous,
                recordedDoseDates(currentDoses).size(),
                recordedDoseDates(previousDoses).size(),
                perSchedule,
                ReportFeedbackRules.texts(ReportFeedbackRules.medication(days, current, previous, recentMissed)));
    }

    private static List<MedicationDose> within(List<MedicationDose> doses, LogicalDateRange range) {
        return doses.stream().filter(dose -> range.contains(dose.date())).toList();
    }

    /**
     * 복약 기록(먹음·안 먹음)이 있는 회차 날짜
     */
    private static Set<LocalDate> recordedDoseDates(List<MedicationDose> doses) {
        return doses.stream()
                .filter(dose -> dose.record() != null)
                .map(MedicationDose::date)
                .collect(Collectors.toSet());
    }
}
