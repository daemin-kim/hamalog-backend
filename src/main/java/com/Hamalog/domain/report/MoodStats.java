package com.Hamalog.domain.report;

import com.Hamalog.domain.activity.LogicalDateRange;
import com.Hamalog.domain.diary.MoodType;
import java.time.LocalDate;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 기간 마음(기분) 통계 (마음 일기는 하루 1개)
 *
 * @param recordDays   일기를 쓴 날 수
 * @param distribution 기분별 일수 (7가지 모두 포함)
 * @param ranking      기록된 기분 순위 (일수 많은 순 → 같으면 최근 기록 우선, ux report.md 주요 감정)
 * @param daily        날짜별 기분 (기록한 날만, 날짜 오름차순)
 */
public record MoodStats(
        int recordDays,
        Map<MoodType, Integer> distribution,
        List<MoodCount> ranking,
        List<MoodEntry> daily
) {

    /**
     * 날짜별 기분
     */
    public record MoodEntry(LocalDate date, MoodType moodType) {
    }

    /**
     * 기분별 일수
     *
     * @param lastDate 마지막으로 기록한 날
     */
    public record MoodCount(MoodType moodType, int days, LocalDate lastDate) {
    }

    public static MoodStats of(List<MoodEntry> entries, LogicalDateRange period) {
        List<MoodEntry> daily = entries.stream()
                .filter(entry -> period.contains(entry.date()))
                .sorted(Comparator.comparing(MoodEntry::date))
                .toList();

        Map<MoodType, Integer> distribution = new EnumMap<>(MoodType.class);
        for (MoodType moodType : MoodType.values()) {
            distribution.put(moodType, 0);
        }
        daily.forEach(entry -> distribution.merge(entry.moodType(), 1, Integer::sum));

        List<MoodCount> ranking = daily.stream()
                .collect(Collectors.groupingBy(MoodEntry::moodType))
                .entrySet().stream()
                .map(group -> new MoodCount(
                        group.getKey(),
                        group.getValue().size(),
                        group.getValue().stream().map(MoodEntry::date).max(Comparator.naturalOrder()).orElseThrow()))
                .sorted(Comparator.comparingInt(MoodCount::days).reversed()
                        .thenComparing(MoodCount::lastDate, Comparator.reverseOrder()))
                .toList();

        return new MoodStats(daily.size(), Collections.unmodifiableMap(distribution), ranking, daily);
    }

    public boolean hasEnoughData() {
        return ReportPeriod.hasEnoughData(recordDays);
    }

    /**
     * 가장 많이 기록된 기분 (일수가 같으면 모두, 최근 기록 순). 기록 없으면 빈 목록
     */
    public List<MoodCount> topMoods() {
        if (ranking.isEmpty()) {
            return List.of();
        }
        int topDays = ranking.get(0).days();
        return ranking.stream().filter(count -> count.days() == topDays).toList();
    }

    /**
     * 기분이 '고르게' 기록됐는지 — 1위가 1일뿐이거나 4개 이상 동률. 문장·화면이 같은 판정을 쓴다.
     */
    public boolean isEvenlyDistributed() {
        return isEvenlyDistributed(topMoods());
    }

    public static boolean isEvenlyDistributed(List<MoodCount> tops) {
        return !tops.isEmpty() && (tops.get(0).days() <= 1 || tops.size() >= 4);
    }
}
