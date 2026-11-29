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
    MISSED;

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
}
