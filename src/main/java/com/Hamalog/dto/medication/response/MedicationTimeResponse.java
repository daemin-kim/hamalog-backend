package com.Hamalog.dto.medication.response;

import com.Hamalog.domain.medication.MedicationTime;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalTime;

@Schema(description = "복약 알림 시간 응답")
public record MedicationTimeResponse(
        @Schema(description = "알림 시간 ID", example = "1")
        Long medicationTimeId,

        @Schema(description = "복약 스케줄 ID", example = "1")
        Long medicationScheduleId,

        @Schema(description = "복약 시간", example = "09:00:00")
        LocalTime takeTime,

        @Schema(description = "이 시각이 적용되기 시작하는 날짜. null 이면 복용 시작일부터 (스케줄을 만든 날 추가한 시각 - "
                + "시작일을 바꾸면 따라간다). 나중에 추가한 시각은 추가한 날부터. 시각을 수정하면 새 시각은 그날 옛 시각에 기록이 "
                + "있으면 다음 날부터, 없으면 그날부터 (옛 시각이 아직 적용 전이면 그 적용일부터)", example = "2026-11-29",
                nullable = true)
        LocalDate effectiveFrom
) {
    public static MedicationTimeResponse from(MedicationTime medicationTime) {
        return new MedicationTimeResponse(
                medicationTime.getMedicationTimeId(),
                medicationTime.getMedicationSchedule().getMedicationScheduleId(),
                medicationTime.getTakeTime(),
                medicationTime.getEffectiveFrom()
        );
    }
}
