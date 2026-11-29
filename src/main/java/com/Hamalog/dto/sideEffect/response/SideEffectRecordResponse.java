package com.Hamalog.dto.sideEffect.response;

import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectRecord;
import com.Hamalog.domain.sideEffect.SideEffectSideEffectRecord;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "증상(부작용) 기록 상세 응답")
public record SideEffectRecordResponse(
        @Schema(description = "증상 기록 ID", example = "1")
        Long sideEffectRecordId,

        @Schema(description = "회원 ID", example = "1")
        Long memberId,

        @Schema(description = "기록 시각 (서버 저장 시각)")
        LocalDateTime createdAt,

        @Schema(description = "해당 기록의 증상 목록")
        List<SideEffectDetailResponse> sideEffects
) {
    @Schema(description = "기록된 증상 상세")
    public record SideEffectDetailResponse(
            @Schema(description = "증상 ID", example = "9")
            Long sideEffectId,

            @Schema(description = "증상 이름", example = "두통")
            String name,

            @Schema(description = "심각도: 1 약함 · 2 불편함 · 3 심각함", example = "3")
            Integer degree,

            @Schema(description = "시스템 증상 code. 사용자 정의 증상은 null", example = "HEADACHE", nullable = true)
            String code,

            @JsonProperty("isCustom")
            @Schema(description = "사용자 정의(my) 증상 여부", example = "false")
            boolean isCustom
    ) {
        public static SideEffectDetailResponse of(SideEffect sideEffect, Integer degree) {
            return new SideEffectDetailResponse(
                    sideEffect.getSideEffectId(),
                    sideEffect.getName(),
                    degree,
                    sideEffect.getCode(),
                    sideEffect.isCustom()
            );
        }

        public static SideEffectDetailResponse from(SideEffectSideEffectRecord item) {
            return of(item.getSideEffect(), item.getDegree());
        }
    }

    public static SideEffectRecordResponse of(SideEffectRecord record, List<SideEffectDetailResponse> details) {
        return new SideEffectRecordResponse(
                record.getSideEffectRecordId(),
                record.getMember().getMemberId(),
                record.getCreatedAt(),
                details
        );
    }
}
