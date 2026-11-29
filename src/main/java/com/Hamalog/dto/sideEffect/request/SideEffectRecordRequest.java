package com.Hamalog.dto.sideEffect.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;

/**
 * 증상(부작용) 기록 생성 요청
 *
 * 회원은 JWT 토큰으로, 기록 시각은 서버 저장 시각으로 정합니다 (화면에 날짜·시각 입력 없음).
 * 예전 클라이언트가 보내던 memberId·createdAt 은 받지 않고 무시합니다.
 */
@Schema(description = "증상(부작용) 기록 생성 요청")
public record SideEffectRecordRequest(
        @Schema(description = "연계된 복약 스케줄 ID (선택) - 본인 스케줄이 아니면 무시", example = "101", nullable = true)
        Long linkedMedicationScheduleId,

        @NotEmpty(message = "{sideEffect.sideEffects.notEmpty}")
        @Size(max = 50, message = "{sideEffect.sideEffects.size}")
        @Valid
        @Schema(description = "증상 항목 목록 (같은 증상은 한 번만)", requiredMode = Schema.RequiredMode.REQUIRED)
        List<SideEffectItem> sideEffects
) {
    @Schema(description = "증상 항목")
    public record SideEffectItem(
            @NotNull(message = "{sideEffect.sideEffectId.notNull}")
            @Schema(description = "증상 ID (/side-effect/catalog, /side-effect/custom 응답의 sideEffectId)", example = "9",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            Long sideEffectId,

            @NotNull(message = "{sideEffect.degree.notNull}")
            @Min(value = 1, message = "{sideEffect.degree.min}")
            @Max(value = 3, message = "{sideEffect.degree.max}")
            @Schema(description = "심각도: 1 약함 · 2 불편함 · 3 심각함", example = "2", minimum = "1", maximum = "3",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            Integer degree
    ) {}
}
