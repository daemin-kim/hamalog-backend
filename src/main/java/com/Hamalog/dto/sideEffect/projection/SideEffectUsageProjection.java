package com.Hamalog.dto.sideEffect.projection;

import java.time.LocalDateTime;

/**
 * 증상별 마지막 사용(기록) 시각 Projection
 * 최근 증상 목록 계산용 (JPQL Constructor Expression)
 */
public record SideEffectUsageProjection(
        Long sideEffectId,
        LocalDateTime lastUsedAt
) {}
