package com.Hamalog.domain.sleep;

import lombok.Getter;

/**
 * 수면 평가 (수면 시간 기준)
 *
 * 부족 ≤ 5시간 · 최적 5시간 초과 ~ 8시간 30분 미만 · 과다 ≥ 8시간 30분
 * 정본: hamalog-app ux/screens/sleep.md, ux/gaps.md G13
 */
@Getter
public enum SleepEvaluation {

    SHORT("부족"),
    GOOD("최적"),
    LONG("과다");

    /** 이 시간(분) 이하이면 부족 */
    public static final int SHORT_MAX_MINUTES = 5 * 60;

    /** 이 시간(분) 이상이면 과다 */
    public static final int LONG_MIN_MINUTES = 8 * 60 + 30;

    private final String label;

    SleepEvaluation(String label) {
        this.label = label;
    }

    /**
     * 수면 시간(분)으로 평가
     */
    public static SleepEvaluation from(int durationMinutes) {
        if (durationMinutes <= SHORT_MAX_MINUTES) {
            return SHORT;
        }
        if (durationMinutes >= LONG_MIN_MINUTES) {
            return LONG;
        }
        return GOOD;
    }
}
