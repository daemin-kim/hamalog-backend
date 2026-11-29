package com.Hamalog.domain.sideEffect;

import lombok.Getter;

/**
 * 증상(부작용) 그룹
 *
 * 증상 기록 화면의 왼쪽 탭과 오른쪽 섹션 제목이 서로 다른 문구를 쓰므로 둘 다 보관합니다.
 * 선언 순서 = 화면 노출 순서 (EMOTION → PHYSICAL → PHYSIOLOGICAL → COGNITIVE).
 * 정본: hamalog-app design/03-symptom/screens.md "✅ 정본 목록"
 */
@Getter
public enum SideEffectCategory {

    EMOTION("감정 변화", "감정 관련 증상"),
    PHYSICAL("신체", "신체 증상"),
    PHYSIOLOGICAL("생리적", "생리적 변화"),
    COGNITIVE("인지&집중", "인지 & 집중 문제");

    /** 왼쪽 세로 탭 라벨 */
    private final String tabLabel;

    /** 목록 섹션 제목 */
    private final String sectionTitle;

    SideEffectCategory(String tabLabel, String sectionTitle) {
        this.tabLabel = tabLabel;
        this.sectionTitle = sectionTitle;
    }
}
