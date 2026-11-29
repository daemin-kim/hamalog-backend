package com.Hamalog.dto.medication.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;

@Schema(description = "복용 회차 기록 요청 (같은 회차에 다시 보내면 덮어쓴다)")
public record DoseRecordRequest(
        @NotNull(message = "복용 상태는 필수입니다")
        @Schema(description = "기록할 상태", example = "TAKEN", requiredMode = Schema.RequiredMode.REQUIRED)
        Status status,

        @Schema(description = "복용 시각 (선택, TAKEN 일 때만 사용. 생략 시 현재 시각, 미래 시각은 400)",
                example = "2026-11-29T09:10:00", nullable = true)
        LocalDateTime takenAt
) {
    /**
     * 저장 가능한 상태 (나머지 상태는 서버가 계산)
     */
    public enum Status {
        TAKEN,
        SKIPPED
    }
}
