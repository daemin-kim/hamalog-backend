package com.Hamalog.dto.sleep.response;

import com.Hamalog.domain.sleep.SleepEvaluation;
import com.Hamalog.domain.sleep.SleepRecord;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Schema(description = "수면 기록 응답")
public record SleepRecordResponse(
        @Schema(description = "수면 기록 ID", example = "1")
        Long sleepRecordId,

        @Schema(description = "회원 ID", example = "1")
        Long memberId,

        @Schema(description = "기록 날짜 (= 기상 날짜)", example = "2026-11-29")
        LocalDate recordDate,

        @Schema(description = "취침 시각", example = "2026-11-28T23:40:00")
        LocalDateTime sleepAt,

        @Schema(description = "기상 시각", example = "2026-11-29T07:30:00")
        LocalDateTime wakeAt,

        @Schema(description = "수면 시간 (분)", example = "470")
        int durationMinutes,

        @Schema(description = "수면 평가: SHORT 부족(≤300분) · GOOD 최적 · LONG 과다(≥510분)", example = "GOOD")
        SleepEvaluation evaluation,

        @Schema(description = "개운했나요? true / false / null", example = "true", nullable = true)
        Boolean refreshed,

        @Schema(description = "생성 시각", example = "2026-11-29T07:35:12")
        LocalDateTime createdAt,

        @Schema(description = "마지막 수정 시각 (수정한 적 없으면 null)", nullable = true)
        LocalDateTime updatedAt
) {
    public static SleepRecordResponse from(SleepRecord sleepRecord) {
        return new SleepRecordResponse(
                sleepRecord.getSleepRecordId(),
                sleepRecord.getMember().getMemberId(),
                sleepRecord.getRecordDate(),
                sleepRecord.getSleepAt(),
                sleepRecord.getWakeAt(),
                sleepRecord.getDurationMinutes(),
                sleepRecord.getEvaluation(),
                sleepRecord.getRefreshed(),
                sleepRecord.getCreatedAt(),
                sleepRecord.getUpdatedAt()
        );
    }
}
