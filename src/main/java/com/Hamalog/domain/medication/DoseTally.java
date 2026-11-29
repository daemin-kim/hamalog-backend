package com.Hamalog.domain.medication;

import java.util.Collection;

/**
 * 복용 회차 상태별 집계
 *
 * 이행률 = (TAKEN + TAKEN_LATE) / (TAKEN + TAKEN_LATE + SKIPPED + MISSED) × 100 (소수 첫째 자리).
 * UPCOMING·DUE 회차는 분모에서 제외하므로 이행률은 100% 를 넘을 수 없다.
 * 기록하지 않은 등록 전 회차(BEFORE_REGISTRATION, D44)는 전체 회차 수에서도 빠진다.
 *
 * @param scheduled 전체 회차 수 (UPCOMING·DUE 포함, BEFORE_REGISTRATION 제외)
 * @param taken     TAKEN 회차 수
 * @param takenLate TAKEN_LATE 회차 수
 * @param skipped   SKIPPED 회차 수
 * @param missed    MISSED 회차 수
 */
public record DoseTally(int scheduled, int taken, int takenLate, int skipped, int missed) {

    public static final DoseTally EMPTY = new DoseTally(0, 0, 0, 0, 0);

    public static DoseTally of(Collection<MedicationDose> doses) {
        int taken = 0;
        int takenLate = 0;
        int skipped = 0;
        int missed = 0;
        int scheduled = 0;
        for (MedicationDose dose : doses) {
            if (dose.status().isScheduled()) {
                scheduled++;
            }
            switch (dose.status()) {
                case TAKEN -> taken++;
                case TAKEN_LATE -> takenLate++;
                case SKIPPED -> skipped++;
                case MISSED -> missed++;
                default -> {
                    // UPCOMING, DUE 는 전체 회차 수에만 포함, BEFORE_REGISTRATION 은 어디에도 넣지 않음
                }
            }
        }
        return new DoseTally(scheduled, taken, takenLate, skipped, missed);
    }

    /**
     * 이행률 분자 (TAKEN + TAKEN_LATE)
     */
    public int takenTotal() {
        return taken + takenLate;
    }

    /**
     * 이행률 분모 (TAKEN + TAKEN_LATE + SKIPPED + MISSED)
     */
    public int counted() {
        return taken + takenLate + skipped + missed;
    }

    /**
     * 이행률 (%) - 분모가 0 이면 0.0
     */
    public double rate() {
        return percentage(takenTotal(), counted());
    }

    public static double percentage(long numerator, long denominator) {
        if (denominator <= 0) {
            return 0.0;
        }
        return Math.round((double) numerator / denominator * 1000) / 10.0;
    }
}
