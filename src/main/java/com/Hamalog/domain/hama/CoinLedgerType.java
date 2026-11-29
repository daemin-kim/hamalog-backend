package com.Hamalog.domain.hama;

/**
 * 코인 내역 종류
 */
public enum CoinLedgerType {

    /** 미션 달성 적립 (+) */
    MISSION,

    /** 아이템 구매 사용 (−) */
    PURCHASE,

    /** 운영 조정 (관리자 전용, 사용자 API 없음) */
    ADJUST
}
