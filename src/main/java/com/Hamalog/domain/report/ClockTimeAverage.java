package com.Hamalog.domain.report;

import java.time.LocalTime;
import java.util.Collection;

/**
 * 자정을 넘는 시각의 평균 (평균 취침·기상 시각, ux report.md "평균 시각은 자정 넘김 보정")
 *
 * 23:00 과 01:00 의 평균은 12:00 이 아니라 00:00 이다.
 * 1) 시각을 24시간 원 위의 각도로 보고 평균 방향을 구한 뒤, 2) 그 반대편(12시간 뒤)을 하루의 시작점으로 잡아
 * 모든 시각을 그 시작점부터의 분으로 펼쳐 산술 평균을 낸다. 모여 있는 시각은 자정을 넘어도 끊기지 않는다.
 */
public final class ClockTimeAverage {

    private static final int MINUTES_PER_DAY = 24 * 60;
    private static final double EPSILON = 1e-9;

    private ClockTimeAverage() {
    }

    /**
     * 평균 시각 (분 단위 반올림). 비어 있으면 null
     */
    public static LocalTime of(Collection<LocalTime> times) {
        if (times == null || times.isEmpty()) {
            return null;
        }

        double sumSin = 0;
        double sumCos = 0;
        for (LocalTime time : times) {
            double angle = 2 * Math.PI * minuteOfDay(time) / MINUTES_PER_DAY;
            sumSin += Math.sin(angle);
            sumCos += Math.cos(angle);
        }
        // 평균 방향이 정해지지 않으면(정반대 시각만 있는 경우 등) 정오를 시작점으로 쓴다
        double pivot = 12 * 60;
        if (Math.hypot(sumSin, sumCos) > EPSILON) {
            double meanMinutes = Math.atan2(sumSin, sumCos) / (2 * Math.PI) * MINUTES_PER_DAY;
            pivot = floorMod(meanMinutes + MINUTES_PER_DAY / 2.0);
        }

        double sum = 0;
        for (LocalTime time : times) {
            sum += floorMod(minuteOfDay(time) - pivot);
        }
        long averageMinute = Math.round(sum / times.size() + pivot);
        return LocalTime.MIDNIGHT.plusMinutes(Math.floorMod(averageMinute, MINUTES_PER_DAY));
    }

    private static int minuteOfDay(LocalTime time) {
        return time.getHour() * 60 + time.getMinute();
    }

    private static double floorMod(double minutes) {
        double mod = minutes % MINUTES_PER_DAY;
        return mod < 0 ? mod + MINUTES_PER_DAY : mod;
    }
}
