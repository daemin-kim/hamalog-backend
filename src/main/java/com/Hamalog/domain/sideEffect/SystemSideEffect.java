package com.Hamalog.domain.sideEffect;

import lombok.Getter;

/**
 * 시스템 기본 증상 마스터 정의 (19개)
 *
 * 상수 이름이 곧 {@code side_effect.code} 입니다. 표시 이름은 바뀔 수 있으므로 앱·리포트는 code 를 키로 씁니다.
 * sortOrder 는 디자인 정본 표의 "순서"(2열 그리드 왼→오, 위→아래) 그대로입니다.
 * 정본: hamalog-app design/03-symptom/screens.md "✅ 정본 목록" (HEARTBURN 은 UX 결정 D23 으로 추가)
 *
 * Flyway V8 시드와 시작 시 시더({@code SideEffectMasterDataInitializer})가 모두 이 목록을 기준으로 합니다.
 * 항목을 바꾸면 V8 이후 새 마이그레이션도 함께 추가해야 합니다.
 */
@Getter
public enum SystemSideEffect {

    // 감정
    DEPRESSED(SideEffectCategory.EMOTION, "우울감", 1),
    ANXIOUS(SideEffectCategory.EMOTION, "불안/초조함", 2),
    IRRITABLE(SideEffectCategory.EMOTION, "짜증", 3),
    APATHY(SideEffectCategory.EMOTION, "무감정", 4),
    LETHARGY(SideEffectCategory.EMOTION, "무기력", 5),
    MOOD_SWING(SideEffectCategory.EMOTION, "감정기복 심함", 6),

    // 신체
    NAUSEA(SideEffectCategory.PHYSICAL, "메스꺼움", 7),
    HEARTBURN(SideEffectCategory.PHYSICAL, "속쓰림", 8),
    HEADACHE(SideEffectCategory.PHYSICAL, "두통", 9),
    DIZZINESS(SideEffectCategory.PHYSICAL, "어지러움", 10),
    BOWEL(SideEffectCategory.PHYSICAL, "설사/변비", 11),
    TREMOR(SideEffectCategory.PHYSICAL, "손발 떨림", 12),
    DRY_MOUTH(SideEffectCategory.PHYSICAL, "입 마름", 13),

    // 생리적 변화
    WEIGHT_CHANGE(SideEffectCategory.PHYSIOLOGICAL, "급격한 체중변화", 14),
    APPETITE_CHANGE(SideEffectCategory.PHYSIOLOGICAL, "급격한 식욕 변화", 15),
    LOW_LIBIDO(SideEffectCategory.PHYSIOLOGICAL, "성욕 저하", 16),

    // 인지 & 집중
    INATTENTION(SideEffectCategory.COGNITIVE, "주의력 저하(멍함)", 17),
    MEMORY_LOSS(SideEffectCategory.COGNITIVE, "기억력 감소", 18),
    CONCENTRATION(SideEffectCategory.COGNITIVE, "집중 어려움", 19);

    private final SideEffectCategory category;
    private final String displayName;
    private final int sortOrder;

    SystemSideEffect(SideEffectCategory category, String displayName, int sortOrder) {
        this.category = category;
        this.displayName = displayName;
        this.sortOrder = sortOrder;
    }

    public String getCode() {
        return name();
    }
}
