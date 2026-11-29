package com.Hamalog.domain.report;

import com.Hamalog.domain.activity.LogicalDateRange;
import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectCategory;
import com.Hamalog.domain.sideEffect.SideEffectSideEffectRecord;
import java.time.LocalDate;

/**
 * 증상 기록 항목 1개 (리포트 집계 단위)
 *
 * @param date         기록 시각의 논리적 날짜 (04:00 기준)
 * @param sideEffectId 증상 ID
 * @param code         시스템 증상 code (사용자 정의 증상은 null)
 * @param name         증상 이름
 * @param category     증상 그룹 (사용자 정의 증상은 null)
 * @param degree       심각도 1 약함 · 2 불편함 · 3 심각함
 */
public record SymptomEntry(
        LocalDate date,
        Long sideEffectId,
        String code,
        String name,
        SideEffectCategory category,
        int degree
) {
    public static SymptomEntry from(SideEffectSideEffectRecord item) {
        SideEffect sideEffect = item.getSideEffect();
        return new SymptomEntry(
                LogicalDateRange.logicalDateOf(item.getSideEffectRecord().getCreatedAt()),
                sideEffect.getSideEffectId(),
                sideEffect.getCode(),
                sideEffect.getName(),
                sideEffect.getCategory(),
                item.getDegree());
    }
}
