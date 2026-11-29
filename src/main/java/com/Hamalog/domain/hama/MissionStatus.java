package com.Hamalog.domain.hama;

/**
 * 오늘 미션 상태 (서버 계산값)
 */
public enum MissionStatus {

    /** 아직 달성하지 않음 */
    TODO,

    /** 오늘 달성함 (코인 지급 완료, 하루 상한에 걸렸으면 0코인일 수 있음) */
    DONE
}
