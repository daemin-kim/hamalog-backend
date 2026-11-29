package com.Hamalog.domain.medication;

import java.time.LocalTime;

/**
 * 홈 화면 시간대 (아침 04:00–10:59 / 점심 11:00–16:59 / 저녁 17:00–03:59)
 */
public enum DoseSlot {
    MORNING,
    LUNCH,
    EVENING;

    private static final LocalTime LUNCH_START = LocalTime.of(11, 0);
    private static final LocalTime EVENING_START = LocalTime.of(17, 0);

    /**
     * 복용 시각이 속한 시간대 (04:00 이전 새벽 시각은 전날 저녁)
     */
    public static DoseSlot of(LocalTime takeTime) {
        if (takeTime.isBefore(DosePolicy.DAY_START)) {
            return EVENING;
        }
        if (takeTime.isBefore(LUNCH_START)) {
            return MORNING;
        }
        if (takeTime.isBefore(EVENING_START)) {
            return LUNCH;
        }
        return EVENING;
    }
}
