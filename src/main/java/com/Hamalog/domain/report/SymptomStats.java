package com.Hamalog.domain.report;

import com.Hamalog.domain.activity.LogicalDateRange;
import com.Hamalog.domain.sideEffect.SideEffectCategory;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 기간 증상 통계
 *
 * 하루 점수 = 그날 기록한 증상 심각도의 합 (D5). 같은 증상을 하루에 두 번 기록하면 두 번 다 더한다.
 *
 * @param recordDays   증상을 기록한 날 수
 * @param totalScore   기간 점수 합
 * @param averageScore 기록한 날의 하루 점수 평균 (소수 첫째 자리). 기록 없으면 null
 * @param daily        기간의 모든 날짜 (기록 없는 날은 0점, 항목 없음)
 * @param top          자주 기록한 증상 최대 5개 (기록 횟수 → 점수 합 → 최근 기록 → 이름 순)
 * @param mainCategory 가장 많이 기록된 증상 그룹 (횟수 → 점수 합 → 그룹 순서). 시스템 증상이 없으면 null
 * @param peak         하루 점수가 가장 높은 날 (같으면 최근). 기록 없으면 null
 * @param risingRun    peak 까지 하루 점수가 날마다 높아진 구간 (2일 이상 연속 기록일 때만). 없으면 null
 */
public record SymptomStats(
        int recordDays,
        int totalScore,
        Double averageScore,
        List<DailyScore> daily,
        List<TopSymptom> top,
        SideEffectCategory mainCategory,
        DailyScore peak,
        LogicalDateRange risingRun
) {

    public static final int TOP_LIMIT = 5;

    /**
     * 하루 점수
     *
     * @param items 그날 기록한 증상 (같은 증상은 가장 높은 심각도 하나로 묶음, 심각도 높은 순)
     */
    public record DailyScore(LocalDate date, int score, List<DayItem> items) {
    }

    public record DayItem(Long sideEffectId, String name, int degree) {
    }

    /**
     * 증상별 합계
     *
     * @param count      기록한 횟수
     * @param totalScore 심각도 합
     * @param lastDate   마지막으로 기록한 날
     */
    public record TopSymptom(
            Long sideEffectId,
            String code,
            String name,
            SideEffectCategory category,
            int count,
            int totalScore,
            LocalDate lastDate
    ) {
    }

    public static SymptomStats of(List<SymptomEntry> entries, LogicalDateRange period) {
        List<SymptomEntry> inPeriod = entries.stream().filter(entry -> period.contains(entry.date())).toList();
        Map<LocalDate, List<SymptomEntry>> byDate = inPeriod.stream()
                .collect(Collectors.groupingBy(SymptomEntry::date));

        List<DailyScore> daily = period.dates().stream()
                .map(date -> dailyScore(date, byDate.getOrDefault(date, List.of())))
                .toList();
        int recordDays = byDate.size();
        int totalScore = inPeriod.stream().mapToInt(SymptomEntry::degree).sum();
        Double averageScore = recordDays == 0 ? null : Math.round(totalScore * 10.0 / recordDays) / 10.0;

        DailyScore peak = daily.stream()
                .filter(day -> day.score() > 0)
                .max(Comparator.comparingInt(DailyScore::score).thenComparing(DailyScore::date))
                .orElse(null);

        return new SymptomStats(
                recordDays,
                totalScore,
                averageScore,
                daily,
                topSymptoms(inPeriod),
                mainCategory(inPeriod, period),
                peak,
                risingRun(daily, peak));
    }

    public boolean hasEnoughData() {
        return ReportPeriod.hasEnoughData(recordDays);
    }

    /**
     * 가장 자주 기록한 증상 (top 의 첫 번째, 같으면 점수 합이 큰 쪽). 없으면 null
     */
    public TopSymptom topSymptom() {
        return top.isEmpty() ? null : top.get(0);
    }

    private static DailyScore dailyScore(LocalDate date, List<SymptomEntry> entries) {
        Map<Long, DayItem> highestBySymptom = new LinkedHashMap<>();
        for (SymptomEntry entry : entries) {
            highestBySymptom.merge(entry.sideEffectId(),
                    new DayItem(entry.sideEffectId(), entry.name(), entry.degree()),
                    (a, b) -> a.degree() >= b.degree() ? a : b);
        }
        List<DayItem> items = highestBySymptom.values().stream()
                .sorted(Comparator.comparingInt(DayItem::degree).reversed().thenComparing(DayItem::sideEffectId))
                .toList();
        return new DailyScore(date, entries.stream().mapToInt(SymptomEntry::degree).sum(), items);
    }

    private static List<TopSymptom> topSymptoms(List<SymptomEntry> entries) {
        Map<Long, List<SymptomEntry>> bySymptom = entries.stream()
                .collect(Collectors.groupingBy(SymptomEntry::sideEffectId));
        return bySymptom.values().stream()
                .map(list -> {
                    SymptomEntry first = list.get(0);
                    return new TopSymptom(
                            first.sideEffectId(),
                            first.code(),
                            first.name(),
                            first.category(),
                            list.size(),
                            list.stream().mapToInt(SymptomEntry::degree).sum(),
                            list.stream().map(SymptomEntry::date).max(Comparator.naturalOrder()).orElseThrow());
                })
                // 순위 = 기록 횟수, 같으면 점수 합 (UX: '가장 자주 기록한 증상')
                .sorted(Comparator.comparingInt(TopSymptom::count).reversed()
                        .thenComparing(Comparator.comparingInt(TopSymptom::totalScore).reversed())
                        .thenComparing(TopSymptom::lastDate, Comparator.reverseOrder())
                        .thenComparing(TopSymptom::name))
                .limit(TOP_LIMIT)
                .toList();
    }

    /**
     * 증상 그룹별 기록 횟수·심각도 합 (그룹 증상만, 직접 입력 증상은 빠짐) - 많이 기록된 순 (횟수 → 점수 합 → 그룹 순서).
     * 횟수는 기록한 증상 항목 수다 (같은 날 같은 증상을 두 번 기록하면 2). {@link #mainCategory} 는 이 목록의 첫 그룹.
     *
     * @param count      기록 횟수
     * @param totalScore 심각도 합
     * @param ratio      그룹 증상 전체 횟수 중 비율 (%, 소수 첫째 자리)
     */
    public record CategoryCount(SideEffectCategory category, int count, int totalScore, double ratio) {
    }

    public static List<CategoryCount> categoryCounts(List<SymptomEntry> entries, LogicalDateRange period) {
        Map<SideEffectCategory, int[]> countAndScore = new EnumMap<>(SideEffectCategory.class);
        entries.stream()
                .filter(entry -> period.contains(entry.date()))
                .filter(entry -> Objects.nonNull(entry.category()))
                .forEach(entry -> {
                    int[] values = countAndScore.computeIfAbsent(entry.category(), key -> new int[2]);
                    values[0]++;
                    values[1] += entry.degree();
                });
        int total = countAndScore.values().stream().mapToInt(values -> values[0]).sum();
        // EnumMap 은 그룹 순서로 순회하고 정렬은 안정적이라 횟수·점수가 같으면 앞 그룹이 먼저
        return countAndScore.entrySet().stream()
                .map(entry -> new CategoryCount(entry.getKey(), entry.getValue()[0], entry.getValue()[1],
                        Math.round(entry.getValue()[0] * 1000.0 / total) / 10.0))
                .sorted(Comparator.comparingInt(CategoryCount::count).reversed()
                        .thenComparing(Comparator.comparingInt(CategoryCount::totalScore).reversed()))
                .toList();
    }

    private static SideEffectCategory mainCategory(List<SymptomEntry> entries, LogicalDateRange period) {
        List<CategoryCount> counts = categoryCounts(entries, period);
        return counts.isEmpty() ? null : counts.get(0).category();
    }

    /**
     * peak 에서 거꾸로, 전날 점수가 0 보다 크고 그날보다 낮은 동안 이어지는 구간
     */
    private static LogicalDateRange risingRun(List<DailyScore> daily, DailyScore peak) {
        if (peak == null) {
            return null;
        }
        List<DailyScore> untilPeak = new ArrayList<>();
        for (DailyScore day : daily) {
            untilPeak.add(day);
            if (day.date().equals(peak.date())) {
                break;
            }
        }
        int index = untilPeak.size() - 1;
        while (index > 0) {
            int previousScore = untilPeak.get(index - 1).score();
            if (previousScore <= 0 || previousScore >= untilPeak.get(index).score()) {
                break;
            }
            index--;
        }
        LocalDate start = untilPeak.get(index).date();
        return start.isBefore(peak.date()) ? LogicalDateRange.of(start, peak.date()) : null;
    }
}
