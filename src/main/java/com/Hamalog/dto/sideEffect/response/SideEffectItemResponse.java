package com.Hamalog.dto.sideEffect.response;

import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectCategory;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "증상(부작용) 항목")
public record SideEffectItemResponse(
        @Schema(description = "증상 ID (기록 생성 시 sideEffectId 로 사용)", example = "9")
        Long sideEffectId,

        @Schema(description = "시스템 증상 고정 키. 사용자 정의 증상은 null", example = "HEADACHE", nullable = true)
        String code,

        @Schema(description = "표시 이름", example = "두통")
        String name,

        @Schema(description = "증상 그룹. 사용자 정의 증상은 null", example = "PHYSICAL", nullable = true)
        SideEffectCategory category,

        @Schema(description = "화면 노출 순서 (사용자 정의 증상은 0)", example = "9")
        int sortOrder,

        @JsonProperty("isCustom")
        @Schema(description = "사용자 정의(my) 증상 여부", example = "false")
        boolean isCustom
) {
    public static SideEffectItemResponse from(SideEffect sideEffect) {
        return new SideEffectItemResponse(
                sideEffect.getSideEffectId(),
                sideEffect.getCode(),
                sideEffect.getName(),
                sideEffect.getCategory(),
                sideEffect.getSortOrder(),
                sideEffect.isCustom()
        );
    }
}
