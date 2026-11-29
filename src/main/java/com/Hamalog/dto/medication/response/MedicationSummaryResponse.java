package com.Hamalog.dto.medication.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 복약 현황 요약 응답
 *
 * 이행률은 복용 회차 상태 기준이다: (TAKEN + TAKEN_LATE) / (TAKEN + TAKEN_LATE + SKIPPED + MISSED).
 * 아직 예정 시각 + 2시간이 지나지 않은 회차(UPCOMING·DUE)는 분모에서 제외한다.
 */
@Schema(description = "복약 현황 요약 응답 (회차 상태 기준, 활성 스케줄만)")
public record MedicationSummaryResponse(
        @Schema(description = "활성 복약 스케줄 수", example = "5")
        int totalActiveSchedules,

        @Schema(description = "오늘 전체 회차 수 (아직 시간이 안 된 회차 포함, \"3/5\" 표시용)", example = "12")
        int todayScheduled,

        @Schema(description = "오늘 복용한 회차 수 (TAKEN + TAKEN_LATE)", example = "8")
        int todayTaken,

        @Schema(description = "오늘 복약 이행률 (%) - 분모는 시간이 지난 회차(TAKEN·TAKEN_LATE·SKIPPED·MISSED)", example = "88.9")
        double todayAdherenceRate,

        @Schema(description = "이번 주(월요일~오늘) 복약 이행률 (%)", example = "85.5")
        double weeklyAdherenceRate,

        @Schema(description = "이번 달(1일~오늘) 복약 이행률 (%)", example = "91.2")
        double monthlyAdherenceRate,

        @Schema(description = "활성 복약 스케줄별 요약")
        List<ScheduleSummary> scheduleSummaries
) {
    @Schema(description = "복약 스케줄별 요약 (복약 시작일 ~ 오늘)")
    public record ScheduleSummary(
            @Schema(description = "스케줄 ID", example = "1")
            Long scheduleId,

            @Schema(description = "약 이름", example = "타이레놀")
            String medicationName,

            @Schema(description = "약 별명 (현재 항상 null)", example = "두통약")
            String medicationNickname,

            @Schema(description = "지금까지 시간이 지난 회차 수 (TAKEN·TAKEN_LATE·SKIPPED·MISSED, 기록 없는 회차 포함)",
                    example = "30")
            long totalRecords,

            @Schema(description = "복용한 회차 수 (TAKEN + TAKEN_LATE)", example = "27")
            long takenCount,

            @Schema(description = "이행률 (%) = takenCount / totalRecords", example = "90.0")
            double adherenceRate
    ) {}

    public static MedicationSummaryResponse of(
            int totalActiveSchedules,
            int todayScheduled,
            int todayTaken,
            double todayRate,
            double weeklyRate,
            double monthlyRate,
            List<ScheduleSummary> scheduleSummaries
    ) {
        return new MedicationSummaryResponse(
                totalActiveSchedules, todayScheduled, todayTaken,
                todayRate, weeklyRate, monthlyRate, scheduleSummaries
        );
    }
}
