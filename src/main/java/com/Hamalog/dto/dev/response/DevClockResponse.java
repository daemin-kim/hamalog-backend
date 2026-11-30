package com.Hamalog.dto.dev.response;

import com.Hamalog.common.time.ShiftableClock;
import com.Hamalog.domain.medication.DosePolicy;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * 로컬 개발 시계 상태 ({@code /dev/clock}, 로컬 프로필 전용)
 */
@Schema(description = "로컬 개발 시계 상태")
public record DevClockResponse(
        @Schema(description = "앱(업무) 기준 현재 시각 (서비스 시간대, 초 단위)", example = "2026-12-01T03:59:30")
        LocalDateTime now,

        @Schema(description = "now 의 논리적 날짜 (04:00 기준, 04:00 전이면 전날)", example = "2026-11-30")
        LocalDate logicalDate,

        @Schema(description = "실제 시각과의 차이 (초, 0 이면 실제 시각)", example = "86400")
        long offsetSeconds,

        @Schema(description = "멈춘 시계인지 (true 면 now 가 흐르지 않음)", example = "false")
        boolean fixed
) {

    public static DevClockResponse of(ShiftableClock clock) {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        return new DevClockResponse(
                now,
                DosePolicy.logicalDateOf(now),
                Math.round(clock.offset().toMillis() / 1000.0),
                clock.isFixed());
    }
}
