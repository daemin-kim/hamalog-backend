package com.Hamalog.domain.activity;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Function;

/**
 * 연속 기록일 계산 (순수 도메인 로직)
 *
 * 연속일 N = 오늘(오늘 기록이 아직 없으면 어제)부터 거꾸로 기록한 날이 끊기지 않고 이어진 일수 (ux home.md hero, gaps G20).
 * 오늘·어제 모두 기록이 없으면 0 이다.
 *
 * 이미 읽어 둔 구간의 날짜로 먼저 세고, 연속이 그 구간의 시작까지 이어지면 그 앞 구간을 더 읽어 이어서 센다.
 * 그래서 보통은 추가 조회 없이 끝나고, 아주 긴 연속일 때만 구간 단위로 조회가 늘어난다.
 */
public final class RecordStreak {

    private RecordStreak() {
    }

    /**
     * 연속 기록일
     *
     * @param today       오늘 (논리적 날짜)
     * @param loadedRange recordedDates 를 읽어 둔 구간 (오늘을 포함해야 함)
     * @param recordedDates loadedRange 안의 기록한 날
     * @param olderLoader 더 앞 구간의 기록한 날을 읽는 함수
     * @param extendDays  앞 구간을 한 번에 읽을 일수 (1 이상)
     */
    public static int count(
            LocalDate today,
            LogicalDateRange loadedRange,
            Set<LocalDate> recordedDates,
            Function<LogicalDateRange, Set<LocalDate>> olderLoader,
            int extendDays
    ) {
        if (!loadedRange.contains(today)) {
            throw new IllegalArgumentException("읽어 둔 구간에 오늘이 없습니다: " + loadedRange + ", today=" + today);
        }
        if (extendDays < 1) {
            throw new IllegalArgumentException("앞 구간 일수는 1 이상이어야 합니다: " + extendDays);
        }

        Set<LocalDate> dates = new HashSet<>(recordedDates);
        LocalDate loadedFrom = loadedRange.from();
        LocalDate cursor = dates.contains(today) ? today : today.minusDays(1);
        int streak = 0;

        while (true) {
            if (cursor.isBefore(loadedFrom)) {
                LogicalDateRange older = LogicalDateRange.of(loadedFrom.minusDays(extendDays), loadedFrom.minusDays(1));
                dates.addAll(olderLoader.apply(older));
                loadedFrom = older.from();
            }
            if (!dates.contains(cursor)) {
                return streak;
            }
            streak++;
            cursor = cursor.minusDays(1);
        }
    }
}
