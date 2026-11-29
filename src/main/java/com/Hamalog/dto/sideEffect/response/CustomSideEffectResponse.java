package com.Hamalog.dto.sideEffect.response;

import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectCategory;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "직접 입력 증상 추가 결과. 같은 이름의 증상이 이미 있으면 그 증상을 돌려준다")
public record CustomSideEffectResponse(
        @Schema(description = "증상 ID (기록 생성 시 sideEffectId 로 사용)", example = "41")
        Long sideEffectId,

        @Schema(description = "시스템 증상과 이름이 같아 그 증상을 돌려준 경우의 code, 아니면 null", example = "null", nullable = true)
        String code,

        @Schema(description = "표시 이름", example = "충동 조절 안됨")
        String name,

        @Schema(description = "시스템 증상이면 그룹, 사용자 정의 증상은 null", nullable = true)
        SideEffectCategory category,

        @Schema(description = "화면 노출 순서 (사용자 정의 증상은 0)", example = "0")
        int sortOrder,

        @JsonProperty("isCustom")
        @Schema(description = "사용자 정의(my) 증상 여부", example = "true")
        boolean isCustom,

        @Schema(description = "이번 요청으로 새로 만들었으면 true, 기존 증상을 돌려줬으면 false", example = "true")
        boolean created
) {
    public static CustomSideEffectResponse of(SideEffect sideEffect, boolean created) {
        return new CustomSideEffectResponse(
                sideEffect.getSideEffectId(),
                sideEffect.getCode(),
                sideEffect.getName(),
                sideEffect.getCategory(),
                sideEffect.getSortOrder(),
                sideEffect.isCustom(),
                created
        );
    }
}
