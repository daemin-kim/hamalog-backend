package com.Hamalog.domain.hama;

import com.Hamalog.domain.medication.DosePolicy;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 미션 기간·상한 규칙 (순수 도메인 로직)
 *
 * - 기간 = 앱의 논리적 하루 (04:00 ~ 다음날 04:00, {@link DosePolicy#logicalDateOf}). 서버 시각 기준이다.
 * - 지급은 오늘 기간만 한다. 지난 날짜를 소급 기록해도 그 날의 미션은 지급하지 않는다.
 * - 하루 지급 상한 20코인 (D25). 상한에 걸리면 남은 만큼만 지급한다.
 */
public final class MissionPolicy {

    /** 하루 최대 지급 코인 */
    public static final int DAILY_COIN_CAP = 20;

    private MissionPolicy() {
    }

    /**
     * 현재 시각이 속한 미션 기간 (논리적 날짜)
     */
    public static LocalDate periodOf(LocalDateTime now) {
        return DosePolicy.logicalDateOf(now);
    }

    /**
     * 기간 키 (mission_completion.period_key)
     */
    public static String periodKey(LocalDate period) {
        return period.toString();
    }

    /**
     * 이번에 지급할 코인 = min(보상, 상한 - 오늘 이미 받은 코인), 0 미만이면 0
     */
    public static int coinsToGrant(int reward, int earnedInPeriod) {
        return Math.max(0, Math.min(reward, DAILY_COIN_CAP - earnedInPeriod));
    }
}
