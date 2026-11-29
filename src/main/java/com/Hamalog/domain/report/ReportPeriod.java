package com.Hamalog.domain.report;

import java.util.Arrays;
import java.util.Optional;

/**
 * 리포트 기간 (오늘로 끝나는 7·30·60일, ux report.md · D15)
 */
public enum ReportPeriod {
    DAYS_7(7),
    DAYS_30(30),
    DAYS_60(60);

    /** 기간 안에 기록한 날이 이보다 적으면 "아직 기록이 충분하지 않아요" (D15) */
    public static final int MIN_RECORD_DAYS = 3;

    private final int days;

    ReportPeriod(int days) {
        this.days = days;
    }

    public int getDays() {
        return days;
    }

    public static Optional<ReportPeriod> ofDays(int days) {
        return Arrays.stream(values()).filter(period -> period.days == days).findFirst();
    }

    /**
     * 기록한 날 수가 리포트를 보여줄 만큼인지
     */
    public static boolean hasEnoughData(int recordDays) {
        return recordDays >= MIN_RECORD_DAYS;
    }
}
