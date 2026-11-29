package com.Hamalog.domain.medication;

/**
 * 복용 회차 상태 (서버 계산값)
 *
 * 저장되는 값은 복약 기록의 복용 여부(true/false)와 복용 시각뿐이며,
 * 나머지 상태는 예정 시각과 현재 시각으로 계산한다.
 */
public enum DoseStatus {

    /** 예정 시각 전, 기록 없음 */
    UPCOMING,

    /** 예정 시각 ~ 예정 + 인정 시간, 기록 없음 */
    DUE,

    /** 복용 기록 있음, 복용 시각 ≤ 예정 + 인정 시간 */
    TAKEN,

    /** 복용 기록 있음, 복용 시각 > 예정 + 인정 시간 */
    TAKEN_LATE,

    /** "안 먹음"으로 기록 */
    SKIPPED,

    /** 기록 없이 예정 + 인정 시간 경과 */
    MISSED,

    /**
     * 기록 없음, 스케줄(또는 그 복용 시각)을 등록하기 전에 예정됐던 회차 (D44).
     * 놓침이 아닌 중립 상태 - 기록은 할 수 있고(기록하면 평소 상태), 기록하지 않으면 전체 회차·이행률·놓침·
     * '오늘 약 기록' 미션 판정에서 모두 빠진다. 시작일을 과거로 잡은 경우의 지난 회차도 같다.
     */
    BEFORE_REGISTRATION;

    /**
     * 이행률 분자 포함 여부 (TAKEN, TAKEN_LATE)
     */
    public boolean isTaken() {
        return this == TAKEN || this == TAKEN_LATE;
    }

    /**
     * 이행률 분모 포함 여부 (TAKEN, TAKEN_LATE, SKIPPED, MISSED)
     */
    public boolean isCounted() {
        return isTaken() || this == SKIPPED || this == MISSED;
    }

    /**
     * 그날 예정 회차로 세는지 (BEFORE_REGISTRATION 만 빠짐 - 등록 전 회차는 기록해야 센다)
     */
    public boolean isScheduled() {
        return this != BEFORE_REGISTRATION;
    }
}
