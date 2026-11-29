package com.Hamalog.domain.hama;

import lombok.Getter;

/**
 * 하루 미션 (v1 은 3개, G-3)
 *
 * 상수 이름이 곧 {@code mission_definition.mission_code} 다. 달성 조건은 서버 코드가 판정하고,
 * 제목·보상·노출 여부는 mission_definition 에서 바꾼다 (앱 배포 없이). 여기 값은 처음 넣을 때의 기본값이다.
 * target = 미완료 미션을 눌렀을 때 앱이 이동할 화면 키 (null = 자동 달성이라 이동 없음).
 */
@Getter
public enum MissionCode {

    /** 출석: 그날 POST /hama/attendance 첫 호출 */
    ATTENDANCE("출석", 5, 1, null),

    /** 오늘 약 기록: 오늘 예정된 회차를 모두 TAKEN 또는 SKIPPED 로 기록 (G-1, 먹었는지가 아니라 솔직한 기록에 보상) */
    DOSE_ALL_RECORDED("오늘 약 기록", 10, 2, "HOME_DOSES"),

    /** 기분 기록: 오늘 날짜 마음 일기 작성 (간단 일기 포함) */
    MOOD_RECORDED("기분 기록", 5, 3, "MOOD_DIARY");

    private final String defaultTitle;
    private final int defaultReward;
    private final int defaultSortOrder;
    private final String defaultTarget;

    MissionCode(String defaultTitle, int defaultReward, int defaultSortOrder, String defaultTarget) {
        this.defaultTitle = defaultTitle;
        this.defaultReward = defaultReward;
        this.defaultSortOrder = defaultSortOrder;
        this.defaultTarget = defaultTarget;
    }

    /**
     * 코인 내역 멱등 키 (회원·미션·기간당 1건)
     */
    public String ledgerKey(String periodKey) {
        return "MISSION:" + name() + ":" + periodKey;
    }
}
