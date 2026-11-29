package com.Hamalog.dto.medication.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

@Schema(description = "여러 복용 회차 한 번에 복용 기록 요청 (전체 복약 완료)")
public record DoseBatchRequest(
        @NotNull(message = "날짜는 필수입니다")
        @Schema(description = "회차 날짜 (04:00 기준 논리적 날짜)", example = "2026-11-29",
                requiredMode = Schema.RequiredMode.REQUIRED)
        LocalDate date,

        @NotEmpty(message = "회차 목록은 비어있을 수 없습니다")
        @Size(max = 100, message = "한 번에 최대 100개까지 기록할 수 있습니다")
        @Valid
        @Schema(description = "기록할 회차 목록", requiredMode = Schema.RequiredMode.REQUIRED)
        List<DoseKey> doses,

        @Pattern(regexp = TAKEN_AT_PLANNED, message = "takenAt 은 PLANNED 또는 생략만 가능합니다")
        @Schema(description = "PLANNED 면 각 회차의 예정 시각(아직 오지 않은 회차는 현재 시각)으로, 생략하면 현재 시각으로 기록",
                example = "PLANNED", nullable = true)
        String takenAt
) {
    public static final String TAKEN_AT_PLANNED = "PLANNED";

    @Schema(description = "회차 식별자")
    public record DoseKey(
            @NotNull(message = "스케줄 ID는 필수입니다")
            @Schema(description = "복약 스케줄 ID", example = "1")
            Long scheduleId,

            @NotNull(message = "복용 시각 ID는 필수입니다")
            @Schema(description = "복용 시각 ID", example = "2")
            Long timeId
    ) {
    }

    public boolean usePlannedTime() {
        return TAKEN_AT_PLANNED.equals(takenAt);
    }
}
