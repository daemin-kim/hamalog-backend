package com.Hamalog.dto.medication.response;

import com.Hamalog.domain.medication.DoseTally;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

/**
 * 기간별 복약 이행률 응답
 *
 * 복용 회차 상태 기준: 분모 = 시간이 지난 회차(TAKEN·TAKEN_LATE·SKIPPED·MISSED, 기록 없는 회차 포함),
 * 분자 = TAKEN + TAKEN_LATE. 아직 예정 시각 + 2시간이 지나지 않은 회차와 미래 날짜는 분모에서 제외한다.
 */
@Schema(description = "복약 이행률 통계 응답 (회차 상태 기준, 활성 스케줄만)")
public record MedicationAdherenceResponse(
        @Schema(description = "통계 기간 시작일", example = "2025-12-01")
        LocalDate startDate,

        @Schema(description = "통계 기간 종료일", example = "2025-12-31")
        LocalDate endDate,

        @Schema(description = "기간 내 시간이 지난 회차 수 (TAKEN·TAKEN_LATE·SKIPPED·MISSED)", example = "90")
        long totalScheduled,

        @Schema(description = "복용한 회차 수 (TAKEN + TAKEN_LATE)", example = "82")
        long totalTaken,

        @Schema(description = "복약 이행률 (%)", example = "91.1")
        double adherenceRate,

        @Schema(description = "회차가 있었는데 하나도 복용하지 않은 날짜 목록 (scheduled > 0 && taken == 0)")
        List<LocalDate> missedDates,

        @Schema(description = "일별 복약 통계")
        List<DailyAdherenceStat> dailyStats
) {
    @Schema(description = "일별 복약 통계")
    public record DailyAdherenceStat(
            @Schema(description = "날짜", example = "2025-12-15")
            LocalDate date,

            @Schema(description = "그날 시간이 지난 회차 수 (TAKEN·TAKEN_LATE·SKIPPED·MISSED)", example = "3")
            int scheduled,

            @Schema(description = "그날 복용한 회차 수 (TAKEN + TAKEN_LATE)", example = "2")
            int taken,

            @Schema(description = "이행률 (%)", example = "66.7")
            double rate
    ) {}

    /**
     * 통계 계산 팩토리 메서드
     */
    public static MedicationAdherenceResponse of(
            LocalDate startDate,
            LocalDate endDate,
            long totalScheduled,
            long totalTaken,
            List<LocalDate> missedDates,
            List<DailyAdherenceStat> dailyStats
    ) {
        double rate = DoseTally.percentage(totalTaken, totalScheduled);
        return new MedicationAdherenceResponse(
                startDate, endDate, totalScheduled, totalTaken, rate, missedDates, dailyStats
        );
    }
}
