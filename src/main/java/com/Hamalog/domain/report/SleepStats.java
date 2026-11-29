package com.Hamalog.domain.report;

import com.Hamalog.domain.sleep.SleepEvaluation;
import com.Hamalog.domain.sleep.SleepRecord;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 기간 수면 통계 (기록 날짜 = 기상 날짜, 하루 1건)
 *
 * @param recordDays             기록한 날 수
 * @param averageDurationMinutes 평균 수면 시간(분, 반올림). 기록 없으면 null
 * @param averageSleepTime       평균 취침 시각 (자정 넘김 보정). 기록 없으면 null
 * @param averageWakeTime        평균 기상 시각 (자정 넘김 보정). 기록 없으면 null
 * @param evaluationCounts       평가별 일수 (SHORT·GOOD·LONG 모두 포함)
 * @param longest                가장 길게 잔 날 (같으면 최근). 기록 없으면 null
 * @param shortest               가장 짧게 잔 날 (같으면 최근). 기록 없으면 null
 */
public record SleepStats(
        int recordDays,
        Integer averageDurationMinutes,
        LocalTime averageSleepTime,
        LocalTime averageWakeTime,
        Map<SleepEvaluation, Integer> evaluationCounts,
        DurationOnDate longest,
        DurationOnDate shortest
) {

    /**
     * 날짜별 수면 시간
     */
    public record DurationOnDate(LocalDate date, int durationMinutes) {
    }

    public static SleepStats of(List<SleepRecord> records) {
        Map<SleepEvaluation, Integer> evaluationCounts = new EnumMap<>(SleepEvaluation.class);
        for (SleepEvaluation evaluation : SleepEvaluation.values()) {
            evaluationCounts.put(evaluation, 0);
        }
        records.forEach(record -> evaluationCounts.merge(record.getEvaluation(), 1, Integer::sum));

        if (records.isEmpty()) {
            return new SleepStats(0, null, null, null, Collections.unmodifiableMap(evaluationCounts), null, null);
        }

        int averageDuration = (int) Math.round(records.stream()
                .mapToInt(SleepRecord::getDurationMinutes)
                .average()
                .orElse(0));
        LocalTime averageSleepTime = ClockTimeAverage.of(records.stream()
                .map(record -> record.getSleepAt().toLocalTime())
                .toList());
        LocalTime averageWakeTime = ClockTimeAverage.of(records.stream()
                .map(record -> record.getWakeAt().toLocalTime())
                .toList());

        Comparator<SleepRecord> byDurationThenDate = Comparator
                .comparingInt(SleepRecord::getDurationMinutes)
                .thenComparing(SleepRecord::getRecordDate);
        SleepRecord longest = records.stream().max(byDurationThenDate).orElseThrow();
        SleepRecord shortest = records.stream()
                .max(Comparator.comparingInt((SleepRecord record) -> -record.getDurationMinutes())
                        .thenComparing(SleepRecord::getRecordDate))
                .orElseThrow();

        return new SleepStats(
                records.size(),
                averageDuration,
                averageSleepTime,
                averageWakeTime,
                Collections.unmodifiableMap(evaluationCounts),
                new DurationOnDate(longest.getRecordDate(), longest.getDurationMinutes()),
                new DurationOnDate(shortest.getRecordDate(), shortest.getDurationMinutes()));
    }

    public boolean hasEnoughData() {
        return ReportPeriod.hasEnoughData(recordDays);
    }
}
