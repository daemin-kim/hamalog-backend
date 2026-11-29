package com.Hamalog.domain.activity;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

/**
 * 종류별로 기록이 있는 논리적 날짜
 *
 * "기록한 날" = 복약 체크(먹음·안 먹음)·증상·수면·마음 일기 중 하나라도 있는 날 (ux gaps G20).
 * 날짜 기준: 복약 = 회차 날짜(scheduledDate), 수면 = 기상 날짜(recordDate), 일기 = 일기 날짜(diaryDate),
 * 증상 = 기록 시각의 논리적 날짜(04:00 기준).
 *
 * @param doseDates    복약 기록(TAKEN·SKIPPED)이 있는 날
 * @param symptomDates 증상 기록이 있는 날
 * @param sleepDates   수면 기록이 있는 날
 * @param diaryDates   마음 일기가 있는 날
 */
public record RecordDates(
        Set<LocalDate> doseDates,
        Set<LocalDate> symptomDates,
        Set<LocalDate> sleepDates,
        Set<LocalDate> diaryDates
) {

    public static final RecordDates EMPTY = new RecordDates(Set.of(), Set.of(), Set.of(), Set.of());

    public RecordDates {
        doseDates = Set.copyOf(doseDates);
        symptomDates = Set.copyOf(symptomDates);
        sleepDates = Set.copyOf(sleepDates);
        diaryDates = Set.copyOf(diaryDates);
    }

    /**
     * 어떤 기록이든 있는 날 (합집합)
     */
    public Set<LocalDate> all() {
        Set<LocalDate> all = new HashSet<>(doseDates);
        all.addAll(symptomDates);
        all.addAll(sleepDates);
        all.addAll(diaryDates);
        return all;
    }

    public boolean isEmpty() {
        return doseDates.isEmpty() && symptomDates.isEmpty() && sleepDates.isEmpty() && diaryDates.isEmpty();
    }

    /**
     * 구간 안의 기록한 날 수
     */
    public int countDaysWithin(LogicalDateRange range) {
        return (int) all().stream().filter(range::contains).count();
    }
}
