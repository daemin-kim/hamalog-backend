package com.Hamalog.dto.sideEffect.response;

import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectCategory;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

@Schema(description = "최근 & MY 증상 항목 (최근 14일 안에 기록했거나 직접 추가한 증상)")
public record RecentSideEffectResponse(
        @Schema(description = "증상 ID", example = "9")
        Long sideEffectId,

        @Schema(description = "시스템 증상 고정 키. 사용자 정의 증상은 null", example = "HEADACHE", nullable = true)
        String code,

        @Schema(description = "표시 이름", example = "두통")
        String name,

        @Schema(description = "증상 그룹. 사용자 정의 증상은 null", example = "PHYSICAL", nullable = true)
        SideEffectCategory category,

        @JsonProperty("isCustom")
        @Schema(description = "사용자 정의(my) 증상 여부", example = "false")
        boolean isCustom,

        @Schema(description = "마지막 사용 시각 (기록 시각, 사용자 정의 증상은 추가한 시각 포함)", example = "2026-11-29T09:10:00")
        LocalDateTime lastUsedAt
) {
    public static RecentSideEffectResponse of(SideEffect sideEffect, LocalDateTime lastUsedAt) {
        return new RecentSideEffectResponse(
                sideEffect.getSideEffectId(),
                sideEffect.getCode(),
                sideEffect.getName(),
                sideEffect.getCategory(),
                sideEffect.isCustom(),
                lastUsedAt
        );
    }
}
