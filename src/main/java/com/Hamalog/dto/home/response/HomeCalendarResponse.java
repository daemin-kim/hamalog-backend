package com.Hamalog.dto.home.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

@Schema(description = "홈 캘린더 응답 (날짜별 요약 + 연속 기록일)")
public record HomeCalendarResponse(
        @Schema(description = "조회 시작 날짜", example = "2026-11-23")
        LocalDate from,

        @Schema(description = "조회 끝 날짜", example = "2026-11-29")
        LocalDate to,

        @Schema(description = "오늘 (04:00 기준 논리적 날짜. 새벽 04:00 전에는 전날)", example = "2026-11-29")
        LocalDate today,

        @Schema(description = "연속 기록일: 오늘(오늘 기록이 없으면 어제)부터 거꾸로 기록한 날이 이어진 일수. "
                + "기록 = 복약 체크(먹음·안 먹음)·증상·수면·마음 일기 중 하나라도. 오늘·어제 모두 없으면 0", example = "3")
        int streakDays,

        @Schema(description = "기록이 한 번이라도 있는지 (false = 첫 방문 인사)", example = "true")
        boolean hasAnyRecord,

        @ArraySchema(arraySchema = @Schema(description = "from ~ to 의 모든 날짜 (오름차순)"))
        List<CalendarDay> days
) {
    @Schema(description = "날짜별 요약")
    public record CalendarDay(
            @Schema(description = "날짜", example = "2026-11-29")
            LocalDate date,

            @Schema(description = "복약 이행률(%). GET /medication-doses?date= 의 summary.rate 와 같은 계산. "
                    + "그날 예정 회차가 없으면 null", example = "66.7", nullable = true)
            Double doseRate,

            @Schema(description = "증상 기록 있음 (기록 시각 04:00 기준)", example = "true")
            boolean hasSymptom,

            @Schema(description = "수면 기록 있음 (기상 날짜 기준)", example = "false")
            boolean hasSleep,

            @Schema(description = "마음 일기 있음", example = "true")
            boolean hasDiary,

            @JsonProperty("isFuture")
            @Schema(description = "오늘보다 뒤 날짜", example = "false")
            boolean isFuture
    ) {
    }
}
