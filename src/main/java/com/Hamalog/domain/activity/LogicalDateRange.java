package com.Hamalog.domain.activity;

import com.Hamalog.domain.medication.DosePolicy;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 논리적 날짜 구간 [from, to] (양 끝 포함)
 *
 * 하루는 복용 회차와 같은 기준으로 04:00 ~ 다음날 04:00 이다 ({@link DosePolicy#logicalDateOf}).
 * 증상 기록처럼 날짜 없이 시각만 있는 기록은 이 구간의 시작·끝 시각으로 조회한다.
 *
 * @param from 시작 날짜 (포함)
 * @param to   끝 날짜 (포함)
 */
public record LogicalDateRange(LocalDate from, LocalDate to) {

    public LogicalDateRange {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("시작 날짜는 끝 날짜보다 늦을 수 없습니다: " + from + " > " + to);
        }
    }

    public static LogicalDateRange of(LocalDate from, LocalDate to) {
        return new LogicalDateRange(from, to);
    }

    public static LogicalDateRange single(LocalDate date) {
        return new LogicalDateRange(date, date);
    }

    /**
     * to 로 끝나는 days 일 구간
     */
    public static LogicalDateRange endingAt(LocalDate to, int days) {
        if (days < 1) {
            throw new IllegalArgumentException("일수는 1 이상이어야 합니다: " + days);
        }
        return new LogicalDateRange(to.minusDays(days - 1L), to);
    }

    /**
     * 일시가 속한 논리적 날짜 (04:00 이전이면 전날)
     */
    public static LocalDate logicalDateOf(LocalDateTime dateTime) {
        return DosePolicy.logicalDateOf(dateTime);
    }

    /**
     * 구간 일수 (양 끝 포함)
     */
    public int days() {
        return (int) ChronoUnit.DAYS.between(from, to) + 1;
    }

    public boolean contains(LocalDate date) {
        return date != null && !date.isBefore(from) && !date.isAfter(to);
    }

    /**
     * 구간 시작 시각 (from 04:00, 포함)
     */
    public LocalDateTime startAt() {
        return from.atTime(DosePolicy.DAY_START);
    }

    /**
     * 구간 끝 시각 (to 다음날 04:00, 미포함)
     */
    public LocalDateTime endBefore() {
        return to.plusDays(1).atTime(DosePolicy.DAY_START);
    }

    /**
     * 바로 앞의 같은 길이 구간 (예: 11-23~11-29 → 11-16~11-22)
     */
    public LogicalDateRange previous() {
        return new LogicalDateRange(from.minusDays(days()), from.minusDays(1));
    }

    /**
     * 두 구간을 모두 덮는 가장 작은 구간
     */
    public LogicalDateRange span(LogicalDateRange other) {
        LocalDate start = from.isBefore(other.from) ? from : other.from;
        LocalDate end = to.isAfter(other.to) ? to : other.to;
        return new LogicalDateRange(start, end);
    }

    /**
     * 구간의 모든 날짜 (오름차순)
     */
    public List<LocalDate> dates() {
        List<LocalDate> dates = new ArrayList<>(days());
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            dates.add(date);
        }
        return dates;
    }
}
