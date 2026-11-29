package com.Hamalog.dto.medication.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

public record MedicationScheduleActiveRequest(
        @NotNull
        @Schema(description = "true = 다시 복용, false = 복용 끝내기 (기록 보존)", example = "false",
                requiredMode = Schema.RequiredMode.REQUIRED)
        Boolean active
) {}
